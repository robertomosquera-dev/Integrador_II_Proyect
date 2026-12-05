import { test } from 'node:test';
import assert from 'node:assert/strict';
import { mergeSnapshot, refreshLatest, snapshotStream, readUntilKnown } from '../../main/resources/static/admin/js/api/realtime.js';

test('overlap and replay collapse by HTTP id and movementId; HTTP keeps read state', () => {
  const previous = [{id:'a', amount:'1.0000'}, {id:'b'}];
  const messages = [{movementId:'a', amount:'1.0000'}, {movementId:'c'}, {movementId:'c'}];
  assert.deepEqual(mergeSnapshot(previous, messages, m => m.movementId ?? m.id).map(m => m.id ?? m.movementId),
    ['a','b','c']);
});

test('a newer HTTP request prevents an older response from replacing the balance', async () => {
  const resolvers = [], balances = [];
  const refresh = refreshLatest(() => new Promise(resolve => resolvers.push(resolve)), value => balances.push(value));
  const old = refresh(), current = refresh();
  resolvers[1]('15.0000');
  await current;
  resolvers[0]('10.0000');
  await old;
  assert.deepEqual(balances, ['15.0000']);
});

test('events before the snapshot receipt and copies from earlier requests are handled', () => {
  const seen = [];
  const stream = snapshotStream(row => row.id, rows => seen.push(rows.map(row => row.id)));
  const stale = stream.begin();
  stream.message({id:'a'});
  const active = stream.begin();
  stream.message({id:'b'});
  stream.snapshot(stale, [{id:'stale'}]);
  stream.snapshot(active, [{id:'b'}, {id:'c'}]);
  stream.message({id:'b'});
  assert.deepEqual(seen, [['b','c','a'], ['b','c','a']]);
});

test('recovery reads all missing pages through the last known entry', async () => {
  const pages = [['e','d'], ['c','b'], ['a']];
  const reads = [];
  const rows = await readUntilKnown(async page => {
    reads.push(page);
    return {content: pages[page], totalPages: pages.length};
  }, id => id, 'c');
  assert.deepEqual(reads, [0,1]);
  assert.deepEqual(rows, ['e','d','c','b']);
});
