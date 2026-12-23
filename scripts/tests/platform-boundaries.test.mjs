import { strict as assert } from "node:assert"
import { readdirSync, readFileSync } from "node:fs"
import { join } from "node:path"
import test from "node:test"

function sources(root, extension) {
  return readdirSync(root, { recursive: true })
    .filter(path => path.endsWith(extension))
    .map(path => join(root, path))
}

function imports(source) {
  return [...source.matchAll(/^\s*import\s+([\w.]+)/gm)].map(match => match[1])
}

test("common code has no OS, persistence engine or JVM imports", () => {
  const invalid = []
  for (const file of sources("shared/src/commonMain", ".kt")) {
    for (const name of imports(readFileSync(file, "utf8"))) {
      if (/^(android|java|javax|platform|kotlinx\.cinterop|androidx\.(room|health|activity)|com\.google\.android)(\.|$)/.test(name)) {
        invalid.push({ file, name })
      }
    }
  }
  assert.deepEqual(invalid, [])
})

test("Apple and Android device SDKs stay on their own side", () => {
  for (const dir of ["shared/src/androidMain", "app/src/main"]) {
    for (const ext of [".kt", ".java"]) {
      for (const file of sources(dir, ext)) {
        assert(!imports(readFileSync(file, "utf8")).some(name => name.startsWith("platform.")), file)
      }
    }
  }
  for (const file of sources("shared/src/iosMain", ".kt")) {
    assert(!imports(readFileSync(file, "utf8")).some(name => /^(android|androidx\.health|com\.google\.android)\./.test(name)), file)
  }
})

// The Xcode project uses explicit PBX groups. A new adapter or test can otherwise
// be present on disk while silently missing from the corresponding build target.
test("Swift sources are compiled by their own Xcode target", () => {
  const pbx = readFileSync("iosApp/iosApp.xcodeproj/project.pbxproj", "utf8")
    .replace(/\/\*.*?\*\//g, "")
  const identifiers = (kind, body) => [...pbx.matchAll(new RegExp(
    "([A-F0-9]{24})\\s*=\\s*\\{\\s*isa\\s*=\\s*" + kind + ";([^}]+)\\}", "g"
  ))].map(row => [row[1], row[2].match(body)?.[1]?.trim()])
  const files = new Map(identifiers("PBXFileReference", /\bpath\s*=\s*"?([^";]+)/))
  const builds = new Map(identifiers("PBXBuildFile", /\bfileRef\s*=\s*(\w+)/))
  const phases = new Map(identifiers("PBXSourcesBuildPhase", /files\s*=\s*\(([^)]*)\)/))
  const targets = identifiers("PBXNativeTarget", /buildPhases\s*=\s*\(([^)]*)\)/)
  const names = new Map(identifiers("PBXNativeTarget", /\bname\s*=\s*([^;]+)/))
  for (const dir of ["iosApp", "iosAppTests", "iosAppUITests"]) {
    const suffix = dir.slice("iosApp".length)
    const target = targets.find(([id]) => names.get(id) === "YeonsikIosProof" + suffix)
    assert(target, dir)
    const sourceFiles = target[1].split(",").flatMap(id => (phases.get(id.trim()) || "").split(","))
      .map(id => files.get(builds.get(id.trim()))).filter(path => path?.endsWith(".swift"))
    const expected = readdirSync(join("iosApp", dir)).filter(name => name.endsWith(".swift"))
    assert.deepEqual(sourceFiles.sort(), expected.sort(), dir)
  }
})

test("each Android screen is accounted for once in the parity review", () => {
  const routeFile = "app/src/main/java/com/yeonsik/fitnessapp/state/FitnessScreen.java"
  const source = readFileSync(routeFile, "utf8").replace(/\/\*[\s\S]*?\*\/|\/\/[^\n]*/g, "")
  const body = source.match(/\benum\s+FitnessScreen\s*\{([^};]+)/)?.[1]
  assert(body)
  const routes = body.split(",").map(route => route.trim()).filter(Boolean)
  assert(routes.length > 0)
  const review = readFileSync("docs/architecture/ANDROID_IOS_PARITY.md", "utf8")
  const rows = [...review.matchAll(/^\| \x60([A-Z_]+)\x60 \| ([^\n]+)/gm)]
  assert.deepEqual(rows.map(row => row[1]).sort(), routes.sort())
  for (const [, name, detail] of rows) {
    const cells = detail.split("|").map(value => value.trim()).filter(Boolean)
    assert.equal(cells.length, 3, name)
  }
})

test("health SDKs stay in native readers and permission hosts", () => {
  const approved = new Set([
    "integration/wearable/WearableImportActivity.kt",
    "integration/wearable/HealthConnectWorkoutReader.kt",
    "feature/dailyworkout/AndroidDailyWorkoutDialog.kt",
    "feature/dailyworkout/HealthConnectDailyWorkoutReader.kt"
  ])
  for (const dir of ["app/src/main", "shared/src/androidMain"]) {
    for (const ext of [".kt", ".java"]) {
      for (const file of sources(dir, ext)) {
        const names = imports(readFileSync(file, "utf8"))
        if (!names.some(name => name.startsWith("androidx.health.connect."))) continue
        const relative = file.replaceAll("\\", "/").split("/com/yeonsik/fitnessapp/").at(-1)
        assert(approved.has(relative), file)
      }
    }
  }
  for (const file of sources("iosApp/iosApp", ".swift")) {
    if (imports(readFileSync(file, "utf8")).includes("HealthKit")) {
      assert.equal(file, join("iosApp/iosApp", "AppleHealthWorkoutReader.swift"))
    }
  }
})
