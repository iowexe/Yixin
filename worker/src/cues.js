// Cue catalogue on the server. The app's Cues.java has the same ids (a test checks they match);
// the server decides prices, chest odds and who owns what, so coins and items can't be faked.

export const RARITY = ["普通", "稀有", "史诗", "传奇", "神话"];

// source: pass (unlocked by level), shop (bought for coins) or chest (only from chests).
export const CUES = [
  { id: "starter", rarity: 0, source: "pass", level: 1 },
  { id: "maple", rarity: 0, source: "pass", level: 3 },
  { id: "bamboo", rarity: 1, source: "pass", level: 5 },
  { id: "ironwood", rarity: 1, source: "pass", level: 8 },
  { id: "cedar", rarity: 2, source: "pass", level: 11 },
  { id: "blaze", rarity: 2, source: "pass", level: 14 },
  { id: "azure", rarity: 3, source: "pass", level: 18 },
  { id: "obsidian", rarity: 3, source: "pass", level: 22 },
  { id: "stellar", rarity: 3, source: "pass", level: 27 },
  { id: "dragon", rarity: 4, source: "pass", level: 33 },
  { id: "crown", rarity: 4, source: "pass", level: 40 },
  { id: "sakura", rarity: 0, source: "shop", price: 400 },
  { id: "lemon", rarity: 0, source: "shop", price: 400 },
  { id: "mint", rarity: 0, source: "shop", price: 500 },
  { id: "cola", rarity: 0, source: "shop", price: 600 },
  { id: "spark", rarity: 1, source: "chest" },
  { id: "camo", rarity: 1, source: "chest" },
  { id: "candy", rarity: 1, source: "chest" },
  { id: "lava", rarity: 2, source: "chest" },
  { id: "aurora", rarity: 2, source: "chest" },
  { id: "frost", rarity: 2, source: "chest" },
  { id: "gold", rarity: 3, source: "chest" },
  { id: "shadow", rarity: 3, source: "chest" },
  { id: "tide", rarity: 3, source: "chest" },
  { id: "galaxy", rarity: 4, source: "chest" },
  { id: "thunder", rarity: 4, source: "chest" },
  { id: "phoenix", rarity: 4, source: "chest" },
];

// Chance (percent) of each rarity. Common chest results come from the shop cues.
export const CHESTS = {
  basic: { price: 300, odds: [55, 33, 10, 2, 0] },
  gold: { price: 1200, odds: [0, 50, 33, 13, 4] },
};

// Coins back for a cue you already own.
export const DUPLICATE_REFUND = [60, 150, 400, 1000, 2500];

// Coins for a finished online game.
export function coinsFor(mode, win, pots) {
  const base = mode === "ranked" ? (win ? 60 : 25) : (win ? 40 : 15);
  return base + 3 * (pots | 0);
}

export const cueById = (id) => CUES.find((c) => c.id === id) || null;

/** Cues a chest can give at a rarity: chest-only cues, plus the shop cues for common. */
export function chestPool(rarity) {
  return CUES.filter((c) => c.rarity === rarity && (c.source === "chest" || (rarity === 0 && c.source === "shop")));
}

/** Rolls a chest: a number in [0, 100) picks the rarity, a second picks the cue. */
export function rollChest(chest, rand) {
  let x = rand() * 100, rarity = 0;
  for (let i = 0; i < chest.odds.length; i++) {
    if (x < chest.odds[i]) { rarity = i; break; }
    x -= chest.odds[i];
    rarity = i;
  }
  while (rarity > 0 && (!chest.odds[rarity] || !chestPool(rarity).length)) rarity--;   // never land on an empty tier
  const pool = chestPool(rarity);
  return pool[Math.floor(rand() * pool.length)];
}
