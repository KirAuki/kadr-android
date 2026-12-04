// Run from the repository root after extracting the official ml-1m.zip.
import fs from 'node:fs';
import { createHash } from 'node:crypto';
const base = 'research/local/';
const sha = data => createHash('sha256').update(data).digest('hex');
const sourceHash = sha(fs.readFileSync(base+'ml-1m.zip'));
if (sourceHash !== 'a6898adb50b9ca05aa231689da44c217cb524e7ebd39d264c56e2832f2c54e20') throw Error('Unexpected ML-1M archive');
const lines = file => fs.readFileSync(base+'ml-1m/'+file,'latin1').trim().split(/\r?\n/);
const movies = lines('movies.dat').map(line => {
    const [key,title,genre] = line.split('::');
    const year = title.match(/\((\d{4})\)\s*$/);
    return [Number(key),title.replace(/\s*\(\d{4}\)\s*$/,''),year?Number(year[1]):0,genre.replaceAll('|',' · '),0];
});
const index = new Map(movies.map((m,i)=>[m[0],i]));
const profiles = new Map();
for (const line of lines('ratings.dat')) {
    const [user,id,rating,time] = line.split('::').map(Number);
    if (!profiles.has(user)) profiles.set(user,[]);
    profiles.get(user).push([id,rating,time]);
}
const n = movies.length;
const counts = new Uint16Array(n), total = new Uint32Array(n), sums = new Uint32Array(n);
const distribution = movies.map(() => [0, 0, 0, 0, 0]);
const pairs = new Uint16Array(n*n);
const held = [], train = [];
for (const [user,rows] of profiles) {
    const bucket = parseInt(sha('kadr-v1/'+user).slice(0,8),16)%10;
    if (bucket >= 8) {
        rows.sort((a,b)=>a[2]-b[2]||a[0]-b[0]);
        const cut = Math.floor(rows.length*0.8);
        held.push({user,split:bucket===8?'validation':'test',history:rows.slice(0,cut).map(r=>r.slice(0,2)),relevant:rows.slice(cut).filter(r=>r[1]>=4).map(r=>r[0])});
        continue;
    }
    train.push(user);
    const liked = [];
    for (const [id,rating] of rows) {
        const i=index.get(id);
        total[i]++; sums[i]+=rating;
        distribution[i][rating-1]++;
        if (rating>=4) { counts[i]++; liked.push(i); }
    }
    for (const i of liked) for (const j of liked) if(i!==j) pairs[i*n+j]++;
}
const neighbors = movies.map((movie,i)=>{
    const edges=[];
    for (let j=0;j<n;j++) {
        const c = pairs[i*n+j];
        if (c) edges.push([movies[j][0],Number((c / Math.sqrt(counts[i]*counts[j]) * c/(c+10)).toFixed(7))]);
    }
    movie[4] = Number((((sums[i]+15)/(total[i]+5))/5).toFixed(7));
    return [movie[0],edges.sort((a,b)=>b[1]-a[1]||a[0]-b[0]).slice(0,32)];
});
const payload=JSON.stringify({schema:1,dataset:'ml-1m',sourceHash,split:'kadr-v1',trainUsersHash:sha(JSON.stringify(train)),movies,neighbors});
const hash=sha(payload);
fs.writeFileSync(base+'ml-1m.kadr.json',JSON.stringify({sha256:hash,payload}));
fs.writeFileSync(base+'ml-1m.stats.json', JSON.stringify({
    dataset: hash, votes: Object.fromEntries(movies.map((movie, i) => [movie[0], distribution[i]]))
}));
fs.writeFileSync(base+'evaluation.json',JSON.stringify(held));
console.log(JSON.stringify({version:hash.slice(0,12),movies:n,train:train.length,held:held.length,edges:neighbors.reduce((s,r)=>s+r[1].length,0)}));
