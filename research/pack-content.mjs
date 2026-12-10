// Packs the bundled catalogue into one binary asset that the app reads at start-up without parsing JSON or querying
// Room (research/experiments/2026-12-10-startup-breakdown.md): films and co-rating edges of the MovieLens package,
// facts, training rating histograms and content edges.
//
//   node research/pack-content.mjs <ml-32m.kadr.json> <film-facts.json> <ml-32m.stats.json> <film-similar.json> <out.bin>
//
// Format, big-endian (read by FilmContent.kt):
//   "KFC1", u16-string catalogue version (first 12 hex digits of the package SHA-256, also the stats edition),
//   u16-string content version (film-similar.json),
//   u32 films of the package, each: i32 MovieLens ID, u16-string title, i16 year, u16-string genres, f64 popularity;
//   u32 co-rating rows, each: i32 source, u8 edges + (i32 target, f64 similarity);
//   u32 strings, each a u16-string: every title, country, person ID, name and topic once;
//   u32 films, each: i32 MovieLens ID, varint title+1 (0 = none), u16 minutes (0 = none),
//     u8 countries + varint refs, u8 people + (varint ID ref, varint name ref, u8 role 0 d / 1 w / 2 a),
//     u8 topics + varint refs, u8 vote grades + varint counts;
//   u32 similar rows, each: i32 source, u8 edges + (i32 target, i32 similarity × 100000).
// A u16-string is a u16 byte length and UTF-8 bytes. Similarities are stored with the 5 decimals of the JSON, so
// target / 100000.0 is the same double the JSON parser gives.
import { createHash } from 'node:crypto';
import { readFileSync, writeFileSync } from 'node:fs';

const [packagePath, factsPath, statsPath, similarPath, output] = process.argv.slice(2);
const envelope = JSON.parse(readFileSync(packagePath, 'utf8'));
const digest = createHash('sha256').update(envelope.payload).digest('hex');
if (digest !== envelope.sha256) throw Error('MovieLens package checksum mismatch');
const catalogue = JSON.parse(envelope.payload);
const facts = JSON.parse(readFileSync(factsPath, 'utf8'));
const stats = JSON.parse(readFileSync(statsPath, 'utf8'));
const similar = JSON.parse(readFileSync(similarPath, 'utf8'));

const chunks = [];
let size = 0;
const push = buf => { chunks.push(buf); size += buf.length; };
const u8 = n => { if (n < 0 || n > 255) throw Error('u8 ' + n); push(Buffer.from([n])); };
const u16 = n => { if (n < 0 || n > 65535) throw Error('u16 ' + n); const b = Buffer.alloc(2); b.writeUInt16BE(n); push(b); };
const u32 = n => { const b = Buffer.alloc(4); b.writeUInt32BE(n); push(b); };
const i32 = n => { const b = Buffer.alloc(4); b.writeInt32BE(n); push(b); };
const varint = n => { const out = []; do { let b = n & 0x7f; n >>>= 7; out.push(b | (n ? 0x80 : 0)); } while (n); push(Buffer.from(out)); };
const text = s => { const b = Buffer.from(s, 'utf8'); u16(b.length); push(b); };
const i16 = n => { const b = Buffer.alloc(2); b.writeInt16BE(n); push(b); };
const f64 = x => { const b = Buffer.alloc(8); b.writeDoubleBE(x); push(b); };

const strings = new Map();
const ref = s => { if (!strings.has(s)) strings.set(s, strings.size); return strings.get(s); };
const roles = { d: 0, w: 1, a: 2 };
const ids = [...new Set([...Object.keys(facts), ...Object.keys(stats.votes)].map(Number))].sort((a, b) => a - b);
const films = ids.map(id => {
    const f = facts[id] ?? {};
    return {
        id, title: f.ru ? ref(f.ru) + 1 : 0, minutes: f.minutes > 0 ? f.minutes : 0,
        countries: (f.country ?? []).map(ref), topics: (f.topics ?? []).map(ref),
        people: (f.people ?? []).filter(p => p[2] in roles).map(([qid, name, role]) => [ref(qid), ref(name), roles[role]]),
        votes: stats.votes[id] ?? [],
    };
});

if (stats.dataset.slice(0, 12) !== digest.slice(0, 12)) throw Error('Statistics belong to another catalogue');
push(Buffer.from('KFC1'));
text(digest.slice(0, 12));
text(similar.version);
u32(catalogue.movies.length);
for (const [id, title, year, genre, popularity] of catalogue.movies) { i32(id); text(title); i16(year); text(genre); f64(popularity); }
const coRated = catalogue.neighbors.filter(([, edges]) => edges.length);
u32(coRated.length);
for (const [source, edges] of coRated) { i32(source); u8(edges.length); for (const [target, s] of edges) { i32(target); f64(s); } }
u32(strings.size);
for (const s of strings.keys()) text(s);
u32(films.length);
for (const f of films) {
    i32(f.id); varint(f.title); u16(f.minutes);
    u8(f.countries.length); f.countries.forEach(varint);
    u8(f.people.length); for (const [qid, name, role] of f.people) { varint(qid); varint(name); u8(role); }
    u8(f.topics.length); f.topics.forEach(varint);
    u8(f.votes.length); f.votes.forEach(varint);
}
const rows = Object.entries(similar.edges).map(([k, v]) => [Number(k), v]).sort((a, b) => a[0] - b[0]);
u32(rows.length);
for (const [source, edges] of rows) {
    i32(source); u8(edges.length);
    for (const [target, s] of edges) {
        const scaled = Math.round(s * 100000);
        if (Math.abs(scaled / 100000 - s) > 1e-12) throw Error(`similarity ${s} has more than 5 decimals`);
        i32(target); i32(scaled);
    }
}
writeFileSync(output, Buffer.concat(chunks, size));
console.log(JSON.stringify({ version: digest.slice(0, 12), movies: catalogue.movies.length, coRated: coRated.length,
    strings: strings.size, films: films.length, similar: rows.length, bytes: size }));
