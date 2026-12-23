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
