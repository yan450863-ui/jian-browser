const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');
const source = fs.readFileSync(path.join(__dirname, '../../app/src/main/assets/extensions/jian-media-sniffer/player.js'), 'utf8');
const report = source.slice(source.indexOf('  function report('), source.indexOf('  function state('));

function fixture(sniffing = true, observing = true) {
  class Media { constructor() { this.playing = true; } }
  const current = new Media();
  const delivered = [];
  const ctx = vm.createContext({
    HTMLMediaElement: Media, sniffing, observing, document: {hidden:false}, played: new WeakMap(), encryptedMedia: new WeakSet(),
    lastSample: '', lastSent: 0, Date: {now: () => 1000},
    sample: (media) => ({src: 'https://example.test/a.mp4', playing: media.playing, encrypted: false}),
    location: {href: 'https://example.test/page'},
    browser: {runtime: {sendMessage: (message) => {delivered.push(message); return Promise.resolve();}}}
  });
  vm.runInContext(report, ctx);
  return {current, delivered, emit: (type, isTrusted = true) => ctx.report({type, target: current, isTrusted})};
}

test('playing then pause reports a real state change even inside the sample throttle window', () => {
  const {current, delivered, emit} = fixture();
  emit('playing'); current.playing = false; emit('pause');
  assert.deepEqual(delivered.map(x => x.sample.playing), [true, false]);
});

test('lightweight events expose no media URL, and background/untrusted events are ignored', () => {
  const light = fixture(false); light.emit('playing');
  assert.equal(light.delivered.length, 1);
  assert.equal(light.delivered[0].kind, 'playerSignal');
  assert.equal(light.delivered[0].sample, undefined);
  const background = fixture(true, false); background.emit('playing'); assert.equal(background.delivered.length, 0);
  const enabled = fixture(); enabled.emit('playing', false); assert.equal(enabled.delivered.length, 0);
});

test('pause, ended, emptied and error listeners refresh the live toolbar state', () => {
  assert.match(source, /\["loadedmetadata", "playing", "pause", "ended", "emptied", "error", "encrypted"\]\) addEventListener\(event, report, true\)/);
  assert.match(source, /shadow.addEventListener\(event, report, true\)/);
});
