// Node.js 24. Run after signing the HAP, from the openharmony directory.
import { createHash } from 'node:crypto';
import { readFileSync, writeFileSync } from 'node:fs';
import { basename } from 'node:path';
import { registerHooks, stripTypeScriptTypes } from 'node:module';
import assert from 'node:assert/strict';

const model = new URL('../entry/src/main/ets/model/', import.meta.url);
registerHooks({
  resolve(specifier, context, next) {
    if (context.parentURL?.startsWith(model.href) && /^\.\/\w+$/.test(specifier)) {
      return { url: new URL(specifier + '.ts', model).href, shortCircuit: true };
    }
    return next(specifier, context);
  },
  load(url, context, next) {
    if (!url.startsWith(model.href)) return next(url, context);
    return { source: stripTypeScriptTypes(readFileSync(new URL(url), 'utf8')), format: 'module', shortCircuit: true };
  }
});
const { parseRelease, hapUrl, releasePage, checkDue, readUpdateRecord } = await import(new URL('UpdateFeed.ts', model));
const { Options, parseSettings } = await import(new URL('Settings.ts', model));
const oldSettings = new Options();
delete oldSettings.autoUpdateCheck;
assert.equal(parseSettings(JSON.stringify(oldSettings)).autoUpdateCheck, true);
oldSettings.autoUpdateCheck = false;
assert.equal(parseSettings(JSON.stringify(oldSettings)).autoUpdateCheck, false);
const { app } = JSON.parse(readFileSync(new URL('../AppScope/app.json5', import.meta.url), 'utf8'));
const manifest = new URL('../../updates/openharmony.json', import.meta.url);
const [mode, file] = process.argv.slice(2);
assert.ok(['--write', '--check'].includes(mode) && file, 'Use --write or --check followed by the signed .hap path');
const downloadUrl = hapUrl(app.versionName);
assert.equal(basename(file), basename(downloadUrl), 'Use the exact release asset name');
const bytes = readFileSync(file);
const data = {
  schema: 1, bundleName: app.bundleName, versionName: app.versionName, versionCode: app.versionCode,
  releaseUrl: releasePage(app.versionName), downloadUrl, size: bytes.length,
  sha256: createHash('sha256').update(bytes).digest('hex')
};
const json = JSON.stringify(data, null, 2) + '\n';
assert.deepEqual(parseRelease(json), data);
if (mode === '--write') {
  let previous;
  try { previous = parseRelease(readFileSync(manifest, 'utf8')); }
  catch (error) { if (error.code !== 'ENOENT') throw error; }
  if (previous && previous.versionCode >= data.versionCode) {
    assert.deepEqual(previous, data, 'Bump the version before publishing different bytes');
  } else {
    if (previous) assert.notEqual(previous.versionName, data.versionName, 'Use a new release tag');
    writeFileSync(manifest, json);
  }
}
assert.deepEqual(parseRelease(readFileSync(manifest, 'utf8')), data);
const cache = JSON.stringify({ checkedAt: 10, installedCode: app.versionCode - 1, release: data });
const last = readUpdateRecord(cache, app.versionCode - 1);
assert.ok(last.release.versionCode > last.installedCode);
assert.equal(checkDue(last, 10 + 86400000 - 1), false);
assert.equal(checkDue(last, 10 + 86400000), true);
assert.equal(readUpdateRecord(cache, app.versionCode), undefined);
assert.equal(readUpdateRecord('bad', app.versionCode), undefined);
for (const bad of [{ bundleName: 'android' }, { versionCode: -1 }, { versionName: '0.1/../' },
  { downloadUrl: data.downloadUrl.replace('github.com', 'example.org') },
  { releaseUrl: 'https://github.com/yan450863-ui/jian-browser/releases/latest' }, { sha256: 'bad' }]) {
  assert.throws(() => parseRelease(JSON.stringify({ ...data, ...bad })));
}
assert.throws(() => parseRelease('{"schema":1,' + json.slice(1)));
console.log('OK • OpenHarmony feed, release URLs, HAP size and SHA-256, cache and invalid entries');
