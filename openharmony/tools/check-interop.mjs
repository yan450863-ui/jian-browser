// Node 24. Read the same pure TypeScript modules that the ArkTS build consumes.
import assert from 'node:assert/strict';
import { registerHooks, stripTypeScriptTypes } from 'node:module';
import { readFileSync } from 'node:fs';
const root = new URL('../entry/src/main/ets/model/', import.meta.url);
registerHooks({
  resolve(specifier, context, next) {
    if (context.parentURL?.startsWith(root.href) && /^\.\/\w+$/.test(specifier)) {
      return { url: new URL(specifier + '.ts', root).href, shortCircuit: true };
    }
    return next(specifier, context);
  },
  load(url, context, next) {
    if (!url.startsWith(root.href)) return next(url, context);
    return { source: stripTypeScriptTypes(readFileSync(new URL(url), 'utf8')), format: 'module', shortCircuit: true };
  }
});
const load = name => import(new URL(name, root));
const { Options, parseSettings, androidSettings, exportAndroid } = await load('Settings.ts');
const { readAndroidBookmarks, androidBookmarks, bookmarkHtml, parseBookmarks } = await load('Bookmarks.ts');
const { cleanLink, validSearch } = await load('Personal.ts');
const { destination, ENGINES, suggestionKey } = await load('Address.ts');
assert.equal(suggestionKey(destination('Example.org')), suggestionKey('https://example.org:443/'));
assert.equal(suggestionKey('http://example.org:80?q=Ab'), suggestionKey('http://example.org/?q=Ab'));
assert.notEqual(suggestionKey('http://example.org'), suggestionKey('https://example.org'));
assert.notEqual(suggestionKey('https://example.org/News'), suggestionKey('https://example.org/news'));
assert.notEqual(suggestionKey('https://example.org/a'), suggestionKey('https://example.org/a/'));
const { readFilter, filterTasks } = await load('TransferRows.ets');

const defaults = new Options();
for (let index = 0; index < 11; index++) {
  const options = { ...defaults, engine: index, zoom: 115, dark: true, tabletTopBar: true, tracking: false };
  const encoded = exportAndroid(options);
  const restored = androidSettings(encoded, defaults);
  assert.equal(restored.names.length, 11);
  assert.deepEqual(restored.options, options);
  assert.equal(JSON.parse(encoded).values.search_engine.value, [2,3,0,1,8,9,4,5,6,7,10][index]);
  assert.ok(destination('a b', index).endsWith('a%20b') && ENGINES[index]);
}
assert.equal(androidSettings('{"java_script_enabled"="false","font_size_factor"="1.2"}', defaults).options.zoom, 120);
assert.throws(() => parseSettings('{"dark":true,"d\\u0061rk":false,' + JSON.stringify(defaults).slice(1)));
for (const bad of ['{"format":2,"values":{},"format":2}', '{"java_script_enabled"="1"}',
    '{"format":2,"values":{"font_size_factor":{"type":"float","value":1e999}}}',
    '{"format":2,"values":{"java_script_enabled":{"type":"int","value":1}}}', exportAndroid(defaults) + 'x']) {
  assert.throws(() => androidSettings(bad, defaults));
}
const bookmarks = [{ title: '书签 "A" <B>', folder: '资料 / 甲 & 乙', url: 'https://example.org/a?b=1&c=2' }];
assert.deepEqual(readAndroidBookmarks(androidBookmarks(bookmarks)), bookmarks);
assert.deepEqual(parseBookmarks(bookmarkHtml(bookmarks), []), bookmarks);
assert.deepEqual(readAndroidBookmarks(JSON.stringify(bookmarks[0])), bookmarks);
for (const bad of ['[]', '[{"0":2,"1":"a","2":"https://a","3":1},{"0":1,"1":"b","2":[],"3":1}]',
    '{"title":"x","folder":"","url":"https://a","url":"https://b"}']) {
  assert.throws(() => readAndroidBookmarks(bad));
}
assert.equal(cleanLink('https://example.org/?u=1&utm_source=x#t'), 'https://example.org/?u=1#t');
const signed = 'https://example.org/?utm_medium=x&sig=unchanged';
assert.equal(cleanLink(signed), signed);
assert.ok(validSearch('https://example.org/?q=%s') && !validSearch('https://%s.example.org/'));
assert.equal(readFilter('{"group":"失败","type":1,"sort":3}').sort, 3);
assert.equal(filterTasks([{name:'a.pdf',url:'',status:'已完成'}], '  ', '', 3, 0).length, 1);
const { RequestFilter, parseDomains } = await load('Filters.ts');
const rules = parseDomains('||ads.example.org^\n0.0.0.0 sample.org\n||sample.org^$image\n@@||keep.org^\n');
assert.equal(rules.skipped, 2);
const filter = new RequestFilter();
filter.replace(rules.domains);
assert.ok(filter.matches('https://one.ads.example.org/banner') && filter.matches('https://sample.org:443/'));
assert.ok(!filter.matches('https://noads.example.org/') && !filter.matches('https://example.org/sample.org'));
const { segments } = await load('Translation.ts');
const article = 'hello'.repeat(600) + '雪'.repeat(1499) + '🌞尾声';
const split = segments(article);
assert.equal(split.join(''), article);
assert.ok(split.every(s => s.length <= 1500 && s.isWellFormed()));
console.log('OK • 11 engines, v2 and legacy preferences, bookmarks, links, download filters, domains, text segments');

const { cutoff, recentInputs, readInputs } = await load('History.ts');
assert.deepEqual([0,1,2,3,4,5,6].map(index=>cutoff(index, 36000000000) / 3600000),
  [9999,9976,9952,9832,9280,1240,0]);
assert.throws(()=>cutoff(-1, 1000));
let inputs = [];
for (let i=0; i<12; i++) inputs=recentInputs(inputs, '山湖 '+i, 1000+i);
inputs=recentInputs(inputs, ' 山湖 6 ', 1012);
assert.equal(inputs.length, 10);
assert.equal(inputs[0].input, '山湖 6');
for (const input of ['https://example.org/login','https://example.org?token=a','file:///foo','a@example.org']) {
  assert.equal(recentInputs(inputs,input,1234),inputs);
}
assert.deepEqual(readInputs(JSON.stringify(inputs)),inputs);
console.log('OK • recent inputs and history ranges');
