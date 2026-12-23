import Foundation
import HealthKit
import YeonsikShared

/// One reader per coordinator. The host only receives epoch milliseconds and the shared reply.
@MainActor
func makeDailyWorkoutHealthReader() -> @MainActor (Int64, Int64, IosDailyWorkoutHealthReply) async -> Void {
    let reader = AppleHealthWorkoutReader()
    return { start, end, reply in
        await reader.read(startMillis: start, endMillis: end, reply: reply)
    }
}

// The HealthKit writer identifies the source app. Pairing information stays outside this adapter.
@MainActor
private final class AppleHealthWorkoutReader {
    private lazy var healthStore = HKHealthStore()

    func read(startMillis: Int64, endMillis: Int64, reply: IosDailyWorkoutHealthReply) async {
        guard HKHealthStore.isHealthDataAvailable(),
              let heartRate = HKQuantityType.quantityType(forIdentifier: .heartRate) else {
            reply.fail(message: "이 기기에서 Apple 건강을 사용할 수 없습니다.")
            return
        }
        let workoutType = HKObjectType.workoutType()
        do {
            try await healthStore.requestAuthorization(toShare: [], read: [workoutType, heartRate])
            let from = Date(timeIntervalSince1970: Double(startMillis) / 1_000)
            let to = Date(timeIntervalSince1970: Double(endMillis) / 1_000)
            let workouts = try await samples(of: workoutType, from: from, to: to).compactMap { $0 as? HKWorkout }
            let pulseEnd = max(to, workouts.map(\.endDate).max() ?? to)
            let rateSamples = try await samples(of: heartRate, from: from, to: pulseEnd)
            let sources = workouts.sorted {
                Self.syncVersion($0) < Self.syncVersion($1)
            }.map(Self.workoutSource)
            let bpm = HKUnit.count().unitDivided(by: .minute())
            let heartSamples = rateSamples.compactMap { $0 as? HKQuantitySample }.map {
                DailyHeartRateSample(writer: $0.sourceRevision.source.bundleIdentifier,
                                     timeMillis: $0.startDate.milliseconds, bpm: $0.quantity.doubleValue(for: bpm))
            }
            // HealthKit can return an empty read when the user did not grant access.
            reply.complete(records: sources.isEmpty && heartSamples.isEmpty ? nil :
                DailyWearableRecords(workouts: sources, heartRateSamples: heartSamples))
        } catch {
            reply.fail(message: "Apple 건강 기록을 읽지 못했습니다. 이 앱의 건강 읽기 권한을 확인해 주세요.")
        }
    }

    private func samples(of type: HKSampleType, from: Date, to: Date) async throws -> [HKSample] {
        let predicate = HKQuery.predicateForSamples(withStart: from, end: to, options: .strictStartDate)
        return try await withCheckedThrowingContinuation { continuation in
            let query = HKSampleQuery(sampleType: type, predicate: predicate, limit: HKObjectQueryNoLimit,
                                      sortDescriptors: nil) { _, samples, error in
                if let error { continuation.resume(throwing: error) }
                else { continuation.resume(returning: samples ?? []) }
            }
            healthStore.execute(query)
        }
    }

    private static func workoutSource(_ record: HKWorkout) -> DailyWorkoutSource {
        let activeEnergy = HKQuantityType.quantityType(forIdentifier: .activeEnergyBurned)
            .flatMap { record.statistics(for: $0)?.sumQuantity() }
        let externalID = record.metadata?[HKMetadataKeyExternalUUID] as? String
        let id = externalID.flatMap { $0.isEmpty ? nil : "external:\($0)" } ?? record.uuid.uuidString
        return IosDailyWorkoutHostKt.makeAppleHealthWorkout(
            id: id, writer: record.sourceRevision.source.bundleIdentifier, kindName: kind(record.workoutActivityType),
            startMillis: record.startDate.milliseconds, endMillis: record.endDate.milliseconds,
            durationSeconds: Int32(clamping: Int64(record.duration)),
            distanceMeters: record.totalDistance?.doubleValue(for: .meter()) ?? -1,
            energyKcal: activeEnergy?.doubleValue(for: .kilocalorie()) ?? -1
        )
    }

    private static func syncVersion(_ workout: HKWorkout) -> Int {
        (workout.metadata?[HKMetadataKeySyncVersion] as? NSNumber)?.intValue ?? 0
    }

    private static func kind(_ activity: HKWorkoutActivityType) -> String {
        switch activity {
        case .traditionalStrengthTraining, .functionalStrengthTraining: return "STRENGTH"
        case .running: return "RUNNING"
        case .walking, .hiking: return "WALKING"
        case .cycling: return "CYCLING"
        case .swimming: return "SWIMMING"
        case .elliptical, .rowing, .stairClimbing, .mixedCardio, .highIntensityIntervalTraining: return "CARDIO"
        default: return "OTHER"
        }
    }
}

private extension Date {
    var milliseconds: Int64 { Int64((timeIntervalSince1970 * 1_000).rounded()) }
}
