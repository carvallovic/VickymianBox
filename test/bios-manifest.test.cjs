const test = require("node:test");
const assert = require("node:assert/strict");
const crypto = require("node:crypto");
const fs = require("node:fs");
const fsp = require("node:fs/promises");
const os = require("node:os");
const path = require("node:path");
const { scanBiosDirectory } = require("../scripts/publish-bios-r2.cjs");

test("scanBiosDirectory empareja BIOS declaradas, ignora basura y calcula MD5/SHA-256", async () => {
  const tmpDir = await fsp.mkdtemp(path.join(os.tmpdir(), "vmb-bios-test-"));
  try {
    const neoBytes = Buffer.from("dummy-neogeo-zip-payload");
    const gbaBytes = Buffer.from("dummy-gba-bios");
    const gbaMd5 = crypto.createHash("md5").update(gbaBytes).digest("hex");
    const neoSha256 = crypto.createHash("sha256").update(neoBytes).digest("hex");

    await fsp.mkdir(path.join(tmpDir, "neogeo"), { recursive: true });
    await fsp.mkdir(path.join(tmpDir, "gba"), { recursive: true });
    await fsp.writeFile(path.join(tmpDir, "neogeo", "neogeo.zip"), neoBytes);
    await fsp.writeFile(path.join(tmpDir, "neogeo", ".mrh_bios"), "marker");
    await fsp.writeFile(path.join(tmpDir, "gba", "gba_bios.bin"), gbaBytes);
    await fsp.writeFile(path.join(tmpDir, "gamecontrollerdb.txt"), "noise");

    const runtimeManifest = {
      systems: {
        neogeo: {
          name: "SNK Neo Geo",
          storageFolder: "neogeo",
          android: { engine: "libretro", core: "fbneo", coreLibrary: "libfbneo_libretro_android.so", packagedInApk: true },
          bios: [{ filename: "neogeo.zip", required: true, md5: "", description: "BIOS Neo Geo" }]
        },
        gba: {
          name: "Game Boy Advance",
          storageFolder: "gba",
          android: { engine: "libretro", core: "mgba", coreLibrary: "libmgba_libretro_android.so", packagedInApk: true },
          bios: [{ filename: "gba_bios.bin", required: false, md5: gbaMd5, description: "BIOS GBA" }]
        },
        fds: {
          name: "Famicom Disk System",
          storageFolder: "fds",
          android: { engine: "libretro", core: "fceumm", coreLibrary: "libfceumm_libretro_android.so", packagedInApk: true },
          bios: [{ filename: "disksys.rom", required: true, md5: "ca30b50f880eb660a320674ed365ef7a", description: "BIOS FDS" }]
        }
      }
    };

    const { manifest, found, missing, warnings } = await scanBiosDirectory(
      tmpDir,
      runtimeManifest,
      "https://pub-example.r2.dev"
    );

    assert.equal(found.length, 2);
    assert.equal(manifest.items.length, 2);
    assert.equal(missing.length, 1);
    assert.equal(missing[0].filename, "disksys.rom");
    assert.equal(warnings.length, 0);

    const neoItem = manifest.items.find(i => i.filename === "neogeo.zip");
    assert.ok(neoItem);
    assert.equal(neoItem.sha256, neoSha256);
    assert.equal(neoItem.url, "https://pub-example.r2.dev/bios/neogeo/neogeo.zip");
    assert.equal(neoItem.required, true);
  } finally {
    if (fs.existsSync(tmpDir)) {
      await fsp.rm(tmpDir, { recursive: true, force: true });
    }
  }
});
