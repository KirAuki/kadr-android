import { createHash } from 'node:crypto';
import { readFileSync, mkdtempSync, renameSync, rmSync } from 'node:fs';
import { join, dirname } from 'node:path';
import { DatabaseSync } from 'node:sqlite';

const [source, destination] = process.argv.slice(2);
const { payload, sha256 } = JSON.parse(readFileSync(source, 'utf8'));
const digest = createHash('sha256').update(payload).digest('hex');
if (digest !== sha256) throw Error('MovieLens package checksum mismatch');
const { schema, dataset, movies, neighbors } = JSON.parse(payload);
if (schema !== 1 || !['ml-1m', 'ml-32m'].includes(dataset)) throw Error('Unsupported catalog format');

const offset = 1_000_000;
const workspace = mkdtempSync(join(dirname(destination), 'catalog-'));
const temporary = join(workspace, 'seed.db');
try {
    const db = new DatabaseSync(temporary);
    try {
        db.exec(`
            BEGIN;
            PRAGMA user_version = 4;
            CREATE TABLE movies (id INTEGER NOT NULL PRIMARY KEY, title TEXT NOT NULL, year INTEGER NOT NULL, genre TEXT NOT NULL, popularity REAL NOT NULL);
            CREATE TABLE neighbors (source INTEGER NOT NULL, position INTEGER NOT NULL, target INTEGER NOT NULL, similarity REAL NOT NULL, PRIMARY KEY (source, position));
            CREATE TABLE personal (id INTEGER NOT NULL PRIMARY KEY, saved INTEGER NOT NULL, rating REAL NOT NULL, ratedAt INTEGER NOT NULL DEFAULT 0, savedAt INTEGER NOT NULL DEFAULT 0, hidden INTEGER NOT NULL DEFAULT 0, hiddenAt INTEGER NOT NULL DEFAULT 0);
            CREATE TABLE favorites (id TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL, addedAt INTEGER NOT NULL DEFAULT 0);
            CREATE TABLE settings (name TEXT NOT NULL PRIMARY KEY, value TEXT NOT NULL);
        `);
        const addMovie = db.prepare('INSERT INTO movies (id, title, year, genre, popularity) VALUES (?, ?, ?, ?, ?)');
        for (const [id, title, year, genre, popularity] of movies) {
            addMovie.run(offset + id, title, year, genre, popularity);
        }
        const addEdge = db.prepare('INSERT INTO neighbors (source, position, target, similarity) VALUES (?, ?, ?, ?)');
        for (const [id, edges] of neighbors) {
            for (const [position, [target, similarity]] of edges.entries()) {
                addEdge.run(offset + id, position, offset + target, similarity);
            }
        }
        // «bundled» tells LibraryModel which APK catalogue the database holds, so an update replaces an older one.
        const setting = db.prepare('INSERT INTO settings (name, value) VALUES (?, ?)');
        setting.run('version', digest.slice(0, 12));
        setting.run('bundled', digest.slice(0, 12));
        db.exec('COMMIT');
    } finally {
        db.close();
    }
    renameSync(temporary, destination);
} finally {
    rmSync(workspace, { recursive: true, force: true });
}
