// pwcheck.js ROM DUMP (0.59): metroid.js's password against the one the game itself made. DUMP is drive's `dump` (CPU $0000-$7FFF
// first) taken on the game's password screen, where the game keeps its 18 password bytes at $6988 and their 24 letters at $699A;
// the shift it chose is $6998. Prints one JSON line: { same, mine, game, text }.
const M = require(require('path').join(__dirname, '../app/assets/link/metroid.js'));
const fs = require('fs');
const rom = fs.readFileSync(process.argv[2]), d = fs.readFileSync(process.argv[3]);
const hex = M.SPEC.map(s => { let h = ''; for (let i = 0; i < s[2]; i++) h += d[s[1] + i].toString(16).padStart(2, '0'); return h; }).join('');
const ram = M.parse(hex), items = M.items(rom);
const pw = M.password(ram, items, d[0x6998]);
const hx = a => a.map(x => x.toString(16).padStart(2, '0')).join(' ');
const mine = hx(pw.bytes), game = hx([...d.slice(0x6988, 0x699A)]);
console.log(JSON.stringify({ same: mine === game && M.pwText(pw.chars) === M.pwText([...d.slice(0x699A, 0x69B2)]), mine, game,
  text: [M.pwText(pw.chars), M.pwText([...d.slice(0x699A, 0x69B2)])] }));
