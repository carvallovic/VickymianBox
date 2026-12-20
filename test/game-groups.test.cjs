const assert = require("node:assert/strict");
const test = require("node:test");
const { groupCatalogGames, titleSimilarity } = require("../src/game-groups.cjs");

test("groups catalog entries by console and normalized title without merging different games", () => {
  const games = [
    { id: "3ds:1", consoleId: "3ds", name: "Super Smash Bros. for Nintendo 3DS", region: "USA" },
    { id: "3ds:2", consoleId: "3ds", name: "  SUPER SMASH BROS. FOR NINTENDO 3DS ", region: "Europa" },
    { id: "3ds:3", consoleId: "3ds", name: "Gem Smashers", region: "USA" },
    { id: "snes:1", consoleId: "snes", name: "Super Smash Bros. for Nintendo 3DS", region: "USA" },
    { id: "3ds:4", consoleId: "3ds", name: "", region: "USA" },
    { id: "3ds:5", consoleId: "3ds", name: "", region: "Europa" },
    { id: "gc:1", consoleId: "gamecube", name: "Metal Arms - Glitch in the System", region: "USA" },
    { id: "gc:2", consoleId: "gamecube", name: "Metal Arms : Glitch In The System", region: "Europa" },
    { id: "gc:3", consoleId: "gamecube", name: "Metal Gear Solid : The Twin Snakes", region: "Europa" },
    { id: "gc:4", consoleId: "gamecube", name: "Metal Gear Solid - The Twin Snakes", region: "USA" }
  ];

  const groups = groupCatalogGames(games);

  assert.deepEqual(groups.map(group => group.map(game => game.id).sort()), [
    ["3ds:1", "3ds:2"],
    ["3ds:3"],
    ["snes:1"],
    ["3ds:4"],
    ["3ds:5"],
    ["gc:1", "gc:2"],
    ["gc:3", "gc:4"]
  ]);
});

test("merges near-duplicate titles with >= 90% similarity within the same console while keeping sequels separate", () => {
  const games = [
    { id: "wii:1", consoleId: "wii", name: "Castlevania Judgement", region: "Europa" },
    { id: "wii:2", consoleId: "wii", name: "Castlevania Judgment", region: "USA" },
    { id: "psx:1", consoleId: "psx", name: "Castlevania Judgment", region: "USA" },
    { id: "snes:1", consoleId: "snes", name: "Final Fantasy II", region: "USA" },
    { id: "snes:2", consoleId: "snes", name: "Final Fantasy III", region: "USA" },
    { id: "snes:5", consoleId: "snes", name: "Mega Man X2", region: "USA" },
    { id: "snes:6", consoleId: "snes", name: "Mega Man X3", region: "USA" },
    { id: "snes:7", consoleId: "snes", name: "Mega Man 2", region: "USA" },
    { id: "3do:1", consoleId: "3do", name: "Woody Woodpecker And Friends : Volume One", region: "USA" },
    { id: "3do:2", consoleId: "3do", name: "Woody Woodpecker And Friends : Volume Two", region: "USA" },
    { id: "wii:3", consoleId: "wii", name: "FIFA Soccer 2008", region: "USA" },
    { id: "wii:4", consoleId: "wii", name: "FIFA Soccer 2009", region: "USA" },
    { id: "gc:1", consoleId: "gamecube", name: "Sonic Adventure DX - Director's Cut", region: "USA" },
    { id: "gc:2", consoleId: "gamecube", name: "Sonic Adventure DX - Directors Cut", region: "Europa" },
    { id: "snes:3", consoleId: "snes", name: "101 Dálmatas", region: "Europa" },
    { id: "snes:4", consoleId: "snes", name: "101 Dalmatas", region: "USA" }
  ];

  assert.ok(titleSimilarity("castlevania judgement", "castlevania judgment") >= 0.9);
  const groups = groupCatalogGames(games);

  assert.deepEqual(groups.map(group => group.map(game => game.id).sort()), [
    ["wii:1", "wii:2"],
    ["psx:1"],
    ["snes:1"],
    ["snes:2"],
    ["snes:5"],
    ["snes:6"],
    ["snes:7"],
    ["3do:1"],
    ["3do:2"],
    ["wii:3"],
    ["wii:4"],
    ["gc:1", "gc:2"],
    ["snes:3", "snes:4"]
  ]);
});
