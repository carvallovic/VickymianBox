const fsSync = require("node:fs");
const fs = require("node:fs/promises");
const path = require("node:path");

const legacyProfileName = "pixel-vault-snes";
const brandedProfileName = "VickymianBox ROM Manager";

function getUserDataDirectory(appDataDirectory) {
  const legacyDirectory = path.join(appDataDirectory, legacyProfileName);
  const legacyLocalState = path.join(legacyDirectory, "Local State");
  return fsSync.existsSync(legacyLocalState)
    ? legacyDirectory
    : path.join(appDataDirectory, brandedProfileName);
}

async function copyMissingFiles(sourceDirectory, destinationDirectory) {
  let entries;
  try {
    entries = await fs.readdir(sourceDirectory, { withFileTypes: true });
  } catch (error) {
    if (error.code === "ENOENT") return [];
    throw error;
  }

  const copied = [];
  for (const entry of entries) {
    const sourcePath = path.join(sourceDirectory, entry.name);
    const destinationPath = path.join(destinationDirectory, entry.name);
    if (entry.isDirectory()) {
      copied.push(...await copyMissingFiles(sourcePath, destinationPath));
    } else if (entry.isFile()) {
      await fs.mkdir(destinationDirectory, { recursive: true });
      try {
        await fs.copyFile(sourcePath, destinationPath, fsSync.constants.COPYFILE_EXCL);
        copied.push(destinationPath);
      } catch (error) {
        if (error.code !== "EEXIST") throw error;
      }
    }
  }
  return copied;
}

async function migrateArtworkDirectory(sourceProfile, destinationProfile) {
  if (path.resolve(sourceProfile).toLowerCase() === path.resolve(destinationProfile).toLowerCase()) return [];
  return copyMissingFiles(
    path.join(sourceProfile, "artwork"),
    path.join(destinationProfile, "artwork")
  );
}

module.exports = { getUserDataDirectory, migrateArtworkDirectory };
