const DEFAULT_SIMILARITY_THRESHOLD = 0.9;
const SEQUEL_TOKEN_PATTERN = /\b(?:[a-z]*\d+[a-z]*|i{1,3}|iv|vi{0,3}|ix|x(?:i{1,3}|iv|v|vi|x)?|one|two|three|four|five|six|seven|eight|nine|ten)\b/gi;

function normalizeGameName(name) {
  return String(name || "")
    .normalize("NFKD")
    .replace(/\p{Diacritic}/gu, "")
    .trim()
    .replace(/\p{P}+/gu, " ")
    .replace(/\s+/g, " ")
    .toLocaleLowerCase("es");
}

function extractSequelSignature(normalizedName) {
  const matches = normalizedName.match(SEQUEL_TOKEN_PATTERN);
  return matches ? matches.join("\0") : "";
}

function boundedLevenshtein(a, b, maxDistance) {
  const lenA = a.length;
  const lenB = b.length;
  if (Math.abs(lenA - lenB) > maxDistance) return maxDistance + 1;
  if (a === b) return 0;
  if (maxDistance <= 0) return maxDistance + 1;

  let prev = new Int32Array(lenB + 1);
  let curr = new Int32Array(lenB + 1);
  for (let j = 0; j <= lenB; j += 1) prev[j] = j;

  for (let i = 1; i <= lenA; i += 1) {
    const start = Math.max(1, i - maxDistance);
    const end = Math.min(lenB, i + maxDistance);
    curr[0] = i;
    if (start > 1) curr[start - 1] = maxDistance + 1;

    let rowMin = maxDistance + 1;
    const codeA = a.charCodeAt(i - 1);
    for (let j = start; j <= end; j += 1) {
      const cost = codeA === b.charCodeAt(j - 1) ? 0 : 1;
      const deletion = prev[j] + 1;
      const insertion = curr[j - 1] + 1;
      const substitution = prev[j - 1] + cost;
      const value = deletion < insertion
        ? (deletion < substitution ? deletion : substitution)
        : (insertion < substitution ? insertion : substitution);
      curr[j] = value;
      if (value < rowMin) rowMin = value;
    }
    if (end < lenB) curr[end + 1] = maxDistance + 1;
    if (rowMin > maxDistance) return maxDistance + 1;

    const swap = prev;
    prev = curr;
    curr = swap;
  }

  return prev[lenB];
}

function titleSimilarity(a, b, threshold = DEFAULT_SIMILARITY_THRESHOLD) {
  if (!a || !b) return 0;
  if (a === b) return 1;
  const maxLen = Math.max(a.length, b.length);
  const maxDistance = Math.floor(maxLen * (1 - threshold) + 1e-9);
  if (maxDistance <= 0) return 0;
  const distance = boundedLevenshtein(a, b, maxDistance);
  if (distance > maxDistance) return 0;
  return 1 - (distance / maxLen);
}

function getCandidateBucketKeys(normalizedName, sequelSignature) {
  const keys = new Set();
  const len = normalizedName.length;
  if (len < 10) return [];
  keys.add(`${sequelSignature}\0p:${normalizedName.slice(0, 5)}`);
  keys.add(`${sequelSignature}\0s:${normalizedName.slice(-5)}`);
  if (len >= 20) {
    const mid = Math.floor(len / 2);
    keys.add(`${sequelSignature}\0m:${normalizedName.slice(mid - 2, mid + 3)}`);
  }
  const words = normalizedName.split(" ").filter(word => word.length >= 5);
  words.sort((a, b) => b.length - a.length);
  for (const word of words.slice(0, 2)) {
    keys.add(`${sequelSignature}\0w:${word}`);
  }
  return [...keys];
}

function sortVariants(variants) {
  if (variants.length <= 1) return variants;
  return variants.sort((a, b) => String(a.name || "").localeCompare(String(b.name || ""), "es", { sensitivity: "base", numeric: true })
    || String(a.region || "").localeCompare(String(b.region || ""), "es", { sensitivity: "base" })
    || String(a.file || "").localeCompare(String(b.file || ""), "es", { sensitivity: "base", numeric: true }));
}

function groupCatalogGames(games, { similarityThreshold = DEFAULT_SIMILARITY_THRESHOLD } = {}) {
  const exactGroups = [];
  const exactByKey = new Map();

  for (const game of games) {
    const consoleKey = String(game.consoleId || "").toLocaleLowerCase("en");
    const normalizedName = normalizeGameName(game.name);
    const key = normalizedName
      ? `${consoleKey}\0${normalizedName}`
      : `${consoleKey}\0\0${game.id}`;
    let entry = exactByKey.get(key);
    if (!entry) {
      entry = {
        consoleKey,
        normalizedName,
        sequelSignature: normalizedName ? extractSequelSignature(normalizedName) : "",
        variants: [],
        order: exactGroups.length
      };
      exactByKey.set(key, entry);
      exactGroups.push(entry);
    }
    entry.variants.push(game);
  }

  const byConsole = new Map();
  for (const entry of exactGroups) {
    if (!entry.normalizedName || entry.normalizedName.length < 10) continue;
    let list = byConsole.get(entry.consoleKey);
    if (!list) {
      list = [];
      byConsole.set(entry.consoleKey, list);
    }
    list.push(entry);
  }

  const mergedInto = new Map();

  for (const entries of byConsole.values()) {
    if (entries.length < 2) continue;

    // Prefer entries with more variants (then original order) as canonical cluster representatives
    const ordered = [...entries].sort((a, b) => b.variants.length - a.variants.length || a.order - b.order);
    const buckets = new Map();
    const representatives = [];

    for (const entry of ordered) {
      const bucketKeys = getCandidateBucketKeys(entry.normalizedName, entry.sequelSignature);
      const checked = new Set();
      let bestRep = null;
      let bestScore = 0;

      for (const bucketKey of bucketKeys) {
        const candidates = buckets.get(bucketKey);
        if (!candidates) continue;
        for (const repIndex of candidates) {
          if (checked.has(repIndex)) continue;
          checked.add(repIndex);
          const rep = representatives[repIndex];
          const score = titleSimilarity(entry.normalizedName, rep.normalizedName, similarityThreshold);
          if (score >= similarityThreshold && score > bestScore) {
            bestScore = score;
            bestRep = rep;
          }
        }
      }

      if (bestRep) {
        mergedInto.set(entry, bestRep);
      } else {
        const repIndex = representatives.length;
        representatives.push(entry);
        for (const bucketKey of bucketKeys) {
          let list = buckets.get(bucketKey);
          if (!list) {
            list = [];
            buckets.set(bucketKey, list);
          }
          list.push(repIndex);
        }
      }
    }
  }

  const finalGroups = [];
  for (const entry of exactGroups) {
    const target = mergedInto.get(entry);
    if (target) {
      target.variants.push(...entry.variants);
    } else {
      finalGroups.push(entry);
    }
  }

  return finalGroups.map(entry => sortVariants(entry.variants));
}

module.exports = { groupCatalogGames, normalizeGameName, titleSimilarity };
