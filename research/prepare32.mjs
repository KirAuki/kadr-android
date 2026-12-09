// MovieLens 32M → catalogues of different size for the research stand and the catalogue of the app.
// Run from the repository root:
//   node research/prepare32.mjs [--ship 100]
// Input: research/local/ml-32m (official ml-32m.zip unpacked). Output: research/local/ml32m-stand (all sizes) and
// research/local/ml-32m.kadr.json + ml-32m.stats.json (the catalogue with ≥ --ship training ratings, bundled in the APK).
// Same split and neighbour formula as prepare.mjs (kadr-v1 user hash, 80 % chronological prefix for held-out users,
// positive = rating ≥ 4, cosine × c/(c+10), top 32). A catalogue keeps films with at least T training ratings; its
// neighbour lists are the top 32 among films of the same catalogue, so a smaller catalogue is not a filtered copy.
import fs from 'node:fs';
import os from 'node:os';
import { createHash } from 'node:crypto';
import { Worker, isMainThread, parentPort, workerData } from 'node:worker_threads';

const THRESHOLDS = [500, 100, 20, 10, 1];
const shipArg = process.argv.indexOf('--ship');
const SHIP = shipArg > 0 ? Number(process.argv[shipArg + 1]) : 100;
if (!THRESHOLDS.includes(SHIP)) throw Error('--ship must be one of ' + THRESHOLDS.join(', '));
// ML-32M marks films without genres with this pseudo-genre; the package stores an empty genre instead.
const NO_GENRES = '(no genres listed)';
const TOP = 32;
const SRC = 'research/local/ml-32m/';
const OUT = 'research/local/ml32m-stand/';

if (!isMainThread) {
    // Worker: co-occurrence rows for items i ≡ part (mod parts). acc is private, the CSR and output are shared.
    const { n, part, parts, itemPtr, itemUsers, userPtr, userItems, liked, total, outTarget, outScore, outLen } = workerData;
    const ip = new Int32Array(itemPtr), iu = new Int32Array(itemUsers), up = new Int32Array(userPtr), ui = new Int32Array(userItems);
    const likes = new Int32Array(liked), votes = new Int32Array(total);
    const target = new Int32Array(outTarget), score = new Float64Array(outScore), len = new Uint8Array(outLen);
    const acc = new Int32Array(n), touched = new Int32Array(n);
    const K = THRESHOLDS.length;
    // One bounded min-heap per threshold, ordered by (score asc, id desc): the root is the worst kept edge.
    const hs = Array.from({ length: K }, () => new Float64Array(TOP)), hi = Array.from({ length: K }, () => new Int32Array(TOP));
    const hn = new Int32Array(K);
    const worse = (s1, i1, s2, i2) => s1 < s2 || (s1 === s2 && i1 > i2);
    function push(k, s, j) {
        const S = hs[k], I = hi[k];
        let p;
        if (hn[k] < TOP) { p = hn[k]++; S[p] = s; I[p] = j; while (p > 0) { const q = (p - 1) >> 1; if (!worse(S[p], I[p], S[q], I[q])) break; [S[p], S[q]] = [S[q], S[p]]; [I[p], I[q]] = [I[q], I[p]]; p = q; } return; }
        if (!worse(S[0], I[0], s, j)) return;
        S[0] = s; I[0] = j; p = 0;
        for (;;) {
            const l = 2 * p + 1, r = l + 1; let m = p;
            if (l < TOP && worse(S[l], I[l], S[m], I[m])) m = l;
            if (r < TOP && worse(S[r], I[r], S[m], I[m])) m = r;
            if (m === p) break;
            [S[p], S[m]] = [S[m], S[p]]; [I[p], I[m]] = [I[m], I[p]]; p = m;
        }
    }
    let work = 0;
    for (let i = part; i < n; i += parts) {
        if (likes[i] === 0) continue;
        let t = 0;
        for (let a = ip[i]; a < ip[i + 1]; a++) {
            const u = iu[a];
            for (let b = up[u]; b < up[u + 1]; b++) { const j = ui[b]; if (acc[j]++ === 0) touched[t++] = j; }
            work += up[u + 1] - up[u];
        }
        hn.fill(0);
        const ci = likes[i];
        for (let x = 0; x < t; x++) {
            const j = touched[x], c = acc[j];
            acc[j] = 0;
            if (j === i) continue;
            // Rounded like Number(x.toFixed(7)) in prepare.mjs, so ties break by movie id on the stored value.
            const s = Math.round(c / Math.sqrt(ci * likes[j]) * c / (c + 10) * 1e7) / 1e7;
            const limit = Math.min(votes[i], votes[j]);
            for (let k = K - 1; k >= 0; k--) { if (THRESHOLDS[k] > limit) break; push(k, s, j); }
        }
        for (let k = 0; k < K; k++) {
            if (THRESHOLDS[k] > votes[i]) continue;
            const S = hs[k], I = hi[k], m = hn[k];
            const order = Array.from({ length: m }, (_, x) => x).sort((a, b) => S[b] - S[a] || I[a] - I[b]);
            const base = (k * n + i) * TOP;
            order.forEach((x, y) => { target[base + y] = I[x]; score[base + y] = S[x]; });
            len[k * n + i] = m;
        }
    }
    parentPort.postMessage(work);
} else {
    const t0 = performance.now();
    const log = (...a) => console.log(((performance.now() - t0) / 1000).toFixed(1) + 's', ...a);
    const md5 = file => createHash('md5').update(fs.readFileSync(SRC + file)).digest('hex');
    const sums = Object.fromEntries(fs.readFileSync(SRC + 'checksums.txt', 'utf8').trim().split(/\r?\n/).map(l => l.split(/\s+/).reverse()));
    for (const file of ['movies.csv', 'ratings.csv']) if (md5(file) !== sums[file]) throw Error('Checksum mismatch: ' + file);
    const sourceHash = sums['ratings.csv'];
    log('checksums ok');

    // movies.csv: id,title,genres with RFC 4180 quoting in titles.
    const movies = [];
    for (const line of fs.readFileSync(SRC + 'movies.csv', 'utf8').trim().split(/\r?\n/).slice(1)) {
        const m = line.match(/^(\d+),("(?:[^"]|"")*"|[^,]*),(.*)$/);
        let title = m[2].startsWith('"') ? m[2].slice(1, -1).replaceAll('""', '"') : m[2];
        title = title.trim();
        const year = title.match(/\((\d{4})\)$/);
        movies.push([Number(m[1]), title.replace(/\s*\(\d{4}\)$/, ''), year ? Number(year[1]) : 0,
            m[3] === NO_GENRES ? '' : m[3].replaceAll('|', ' · ')]);
    }
    const n = movies.length;
    const index = new Map(movies.map((m, i) => [m[0], i]));

    // ratings.csv: userId,movieId,rating,timestamp — parsed from bytes; ratings kept in half-stars.
    const R = 32_000_204;
    const ru = new Int32Array(R), ri = new Int32Array(R), rh = new Uint8Array(R), rt = new Int32Array(R);
    {
        const fd = fs.openSync(SRC + 'ratings.csv', 'r'), buf = Buffer.alloc(1 << 24);
        let r = 0, field = 0, num = 0, frac = -1, header = true;
        for (;;) {
            const got = fs.readSync(fd, buf, 0, buf.length, null);
            if (got === 0) break;
            for (let p = 0; p < got; p++) {
                const c = buf[p];
                if (header) { if (c === 10) header = false; continue; }
                if (c === 44 || c === 10) {
                    if (field === 0) ru[r] = num; else if (field === 1) ri[r] = index.get(num);
                    else if (field === 2) rh[r] = num * 2 + (frac === 5 ? 1 : 0);
                    else rt[r++] = num;
                    num = 0; frac = -1; field = c === 10 ? 0 : field + 1;
                } else if (c === 46) frac = 0;
                else if (c >= 48 && c <= 57) { if (frac === 0) frac = c - 48; else if (frac < 0) num = num * 10 + c - 48; }
            }
        }
        fs.closeSync(fd);
        if (r !== R) throw Error('Unexpected rating count ' + r);
    }
    log('ratings parsed', R);

    // Group rows by user (ratings.csv is sorted by user; verify instead of assuming).
    const users = [], start = [];
    for (let r = 0; r < R; r++) {
        if (r === 0 || ru[r] !== ru[r - 1]) {
            if (r > 0 && ru[r] < ru[r - 1]) throw Error('ratings.csv is not grouped by user');
            users.push(ru[r]); start.push(r);
        }
    }
    start.push(R);
    const sha = data => createHash('sha256').update(data).digest('hex');
    const total = new Int32Array(n), liked = new Int32Array(n), halfSums = new Float64Array(n);
    const distribution = new Int32Array(n * 10); // training ratings per film in half stars 0.5 … 5
    const trainUsers = [], held = [];
    const likedRows = [];
    for (let u = 0; u < users.length; u++) {
        const user = users[u], a = start[u], b = start[u + 1];
        const bucket = parseInt(sha('kadr-v1/' + user).slice(0, 8), 16) % 10;
        if (bucket >= 8) {
            const rows = [];
            for (let r = a; r < b; r++) rows.push([movies[ri[r]][0], rh[r] / 2, rt[r]]);
            rows.sort((x, y) => x[2] - y[2] || x[0] - y[0]);
            const cut = Math.floor(rows.length * 0.8);
            held.push({ user, split: bucket === 8 ? 'validation' : 'test', history: rows.slice(0, cut).map(r => [r[0], r[1]]),
                relevant: rows.slice(cut).filter(r => r[1] >= 4).map(r => r[0]) });
            continue;
        }
        trainUsers.push(user);
        const mine = [];
        for (let r = a; r < b; r++) {
            const i = ri[r];
            total[i]++; halfSums[i] += rh[r]; distribution[i * 10 + rh[r] - 1]++;
            if (rh[r] >= 8) { liked[i]++; mine.push(i); }
        }
        likedRows.push(mine);
    }
    log('split', { train: trainUsers.length, held: held.length });

    // CSR in shared memory: user → liked items and item → users.
    const U = likedRows.length, L = likedRows.reduce((s, r) => s + r.length, 0);
    const shared = (T, len) => new T(new SharedArrayBuffer(len * T.BYTES_PER_ELEMENT));
    const userPtr = shared(Int32Array, U + 1), userItems = shared(Int32Array, L);
    let pairs = 0;
    likedRows.forEach((row, u) => { userItems.set(row, userPtr[u]); userPtr[u + 1] = userPtr[u] + row.length; pairs += row.length * row.length; });
    const itemPtr = shared(Int32Array, n + 1), itemUsers = shared(Int32Array, L);
    for (let i = 0; i < n; i++) itemPtr[i + 1] = itemPtr[i] + liked[i];
    const fill = Int32Array.from(itemPtr.subarray(0, n));
    likedRows.forEach((row, u) => { for (const i of row) itemUsers[fill[i]++] = u; });
    likedRows.length = 0;
    const likedS = shared(Int32Array, n), totalS = shared(Int32Array, n);
    likedS.set(liked); totalS.set(total);
    log('csr', { likes: L, pairWork: pairs });

    const K = THRESHOLDS.length;
    const outTarget = new SharedArrayBuffer(K * n * TOP * 4), outScore = new SharedArrayBuffer(K * n * TOP * 8), outLen = new SharedArrayBuffer(K * n);
    const parts = Math.max(1, os.availableParallelism() - 1);
    const work = await Promise.all(Array.from({ length: parts }, (_, part) => new Promise((resolve, reject) => {
        const w = new Worker(new URL(import.meta.url), { workerData: { n, part, parts, itemPtr: itemPtr.buffer, itemUsers: itemUsers.buffer,
            userPtr: userPtr.buffer, userItems: userItems.buffer, liked: likedS.buffer, total: totalS.buffer, outTarget, outScore, outLen } });
        w.on('message', resolve); w.on('error', reject);
    })));
    log('neighbours', { workers: parts, work: work.reduce((s, x) => s + x, 0) });

    fs.mkdirSync(OUT, { recursive: true });
    const target = new Int32Array(outTarget), score = new Float64Array(outScore), len = new Uint8Array(outLen);
    const pop = i => Number((((halfSums[i] / 2 + 15) / (total[i] + 5)) / 5).toFixed(7));
    const trainUsersHash = sha(JSON.stringify(trainUsers));
    const summary = { sourceHash, split: 'kadr-v1', trainUsers: trainUsers.length, heldUsers: held.length,
        validation: held.filter(h => h.split === 'validation').length, likes: L, pairWork: pairs, catalogs: [] };
    for (let k = 0; k < K; k++) {
        const T = THRESHOLDS[k];
        const keep = [];
        for (let i = 0; i < n; i++) if (total[i] >= T) keep.push(i);
        const neighbors = keep.map(i => {
            const base = (k * n + i) * TOP, m = len[k * n + i], row = [];
            for (let y = 0; y < m; y++) row.push([movies[target[base + y]][0], score[base + y]]);
            return [movies[i][0], row];
        });
        const payload = JSON.stringify({ schema: 1, dataset: 'ml-32m', minRatings: T, sourceHash, split: 'kadr-v1', trainUsersHash,
            movies: keep.map(i => [...movies[i], pop(i)]), neighbors });
        const hash = sha(payload);
        const file = `catalog-ge${T}.kadr.json`;
        fs.writeFileSync(OUT + file, JSON.stringify({ sha256: hash, payload }));
        if (T === SHIP) {
            fs.writeFileSync('research/local/ml-32m.kadr.json', JSON.stringify({ sha256: hash, payload }));
            fs.writeFileSync('research/local/ml-32m.stats.json', JSON.stringify({ dataset: hash, votes: Object.fromEntries(
                keep.map(i => [movies[i][0], Array.from(distribution.subarray(i * 10, i * 10 + 10))])) }));
            summary.shipped = { minRatings: T, version: hash.slice(0, 12) };
        }
        const edges = neighbors.reduce((s, r) => s + r[1].length, 0);
        summary.catalogs.push({ minRatings: T, file, version: hash.slice(0, 12), movies: keep.length, edges,
            withNeighbors: neighbors.filter(r => r[1].length).length, withoutGenres: keep.filter(i => !movies[i][3]).length,
            bytes: Buffer.byteLength(payload) });
        log(file, keep.length, edges);
    }
    // Training ratings and positive ratings per film, for long-tail analysis.
    fs.writeFileSync(OUT + 'votes.json', JSON.stringify(Object.fromEntries(movies.map((m, i) => [m[0], [total[i], liked[i]]]).filter(([, v]) => v[0] > 0))));
    fs.writeFileSync(OUT + 'evaluation.json', JSON.stringify(held));
    fs.writeFileSync(OUT + 'summary.json', JSON.stringify(summary, null, 2));
    log('done', JSON.stringify(summary.catalogs));
}
