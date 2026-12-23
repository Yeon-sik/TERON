import XCTest
@testable import YeonsikIosProof

final class SomaDevelopmentTests: XCTestCase {
    func testDisabledByDefaultAndUnrecognizedOrProofOnlyConfigFailsClosed() {
        XCTAssertFalse(SomaDevelopment.configured([:]))
        XCTAssertFalse(SomaDevelopment.configured(["TERON_SOMA_IDENTITY_ENV": "production"]))
        XCTAssertFalse(SomaDevelopment.configured(["TERON_SOMA_DEV_PRODUCT_PROOF": "1"]))
        XCTAssertFalse(SomaDevelopment.configured(["TERON_SOMA_IDENTITY_ENV": "http://127.0.0.1:58421"]))
    }

    #if targetEnvironment(simulator)
    func testDebugSimulatorAcceptsOnlyLocalFoundationAndPlainPaths() {
        XCTAssertTrue(SomaDevelopment.configured(["TERON_SOMA_IDENTITY_ENV": "local-dev"]))
        let local = "http://127.0.0.1:58421"
        for path in ["/v1/accounts", "/v1/sessions/refresh", "/dev/teron/proofs", "/v1/me/products/teron"] {
            XCTAssertEqual(SomaLocalPlatform.destination(base: local, path: path)?.absoluteString, local + path)
        }
        for path in ["//other", "/v1/../x", "/v1/%2e", "/v1/me?send=1", "/v1/me#fragment", "/dev/other"] {
            XCTAssertNil(SomaLocalPlatform.destination(base: local, path: path))
        }
        XCTAssertNil(SomaLocalPlatform.destination(base: "http://127.0.0.1:80", path: "/v1/me"))
        XCTAssertNil(SomaLocalPlatform.destination(base: local + "@invalid.example", path: "/v1/me"))
    }
    #endif
}
