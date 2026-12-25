import test from 'node:test';
import assert from 'node:assert/strict';
import { createFakeGoogle } from './fake-google.mjs';
import { markKey, openStore, parseSheetDate, setAccessToken } from '../../web/sheet-store.js';

async function setup() {
  const google = createFakeGoogle();
  globalThis.fetch = google.fetch;
  setAccessToken('t');
  return { google, store: await openStore('') };
}

test('처음에는 탭 세 개가 있는 시트를 만들고, 다음부터는 그것을 다시 쓴다', async () => {
  const { google, store } = await setup();
  assert.deepEqual(google.files[0].tabs.map((t) => t.title), ['습관', '기록', '일기']);
  assert.deepEqual(google.rows('기록'), [['날짜', '습관', '상태']]);
  assert.equal((await openStore('')).id, store.id);
  assert.equal(google.files.length, 1);
});

test('휴지통에 넣은 시트는 버리고 새로 만든다', async () => {
  const { google, store } = await setup();
  google.files[0].trashed = true;
  assert.notEqual((await openStore(store.id)).id, store.id);
});

test('칸은 V → X → 빈칸으로 돌고 줄은 하나만 쓴다', async () => {
  const { google, store } = await setup();
  const key = markKey('운동', '2026-12-01');
  await store.addHabit('운동');
  // 기다리지 않고 빠르게 눌러도 한 줄이어야 한다.
  await Promise.all([store.setMark('운동', '2026-12-01', 'V'), store.setMark('운동', '2026-12-01', 'X')]);
  assert.equal((await store.read()).marks.get(key), 'X');
  await store.setMark('운동', '2026-12-01', '');
  assert.equal((await store.read()).marks.has(key), false);
  await store.setMark('운동', '2026-12-01', 'V');
  assert.equal(google.rows('기록').length, 2);
});

test('이름을 바꾸면 지난 기록도 따라가고, 같은 이름은 합쳐진다', async () => {
  const { store } = await setup();
  await store.addHabit('운동');
  await store.addHabit('독서');
  await store.setMark('운동', '2026-12-01', 'V');
  await store.renameHabit('운동', '독서');
  const { habits, marks } = await store.read();
  assert.deepEqual(habits, ['독서']);
  assert.equal(marks.get(markKey('독서', '2026-12-01')), 'V');
});

test('습관만 지우면 기록이 남고, 기록까지 지우면 다른 습관은 그대로다', async () => {
  const { store } = await setup();
  for (const name of ['운동', '독서']) {
    await store.addHabit(name);
    await store.setMark(name, '2026-12-01', 'V');
  }
  await store.deleteHabit('운동', false);
  let data = await store.read();
  assert.deepEqual(data.habits, ['독서']);
  assert.equal(data.marks.size, 2);
  await store.deleteHabit('운동', true);
  data = await store.read();
  assert.deepEqual([...data.marks.keys()], [markKey('독서', '2026-12-01')]);
  await store.setMark('독서', '2026-12-02', 'X');
  assert.equal((await store.read()).marks.size, 2);
});

test('일기를 적고 고치고 지운다', async () => {
  const { store } = await setup();
  await store.saveJournal('2026-12-01', '=첫 줄');
  await store.saveJournal('2026-12-01', '고친 줄\n둘째 줄');
  assert.deepEqual([...(await store.read()).journal], [['2026-12-01', '고친 줄\n둘째 줄']]);
  await store.saveJournal('2026-12-01', '');
  assert.equal((await store.read()).journal.size, 0);
});

test('사람이 고친 날짜 모양도 읽는다', () => {
  assert.equal(parseSheetDate('2026. 12. 3'), '2026-12-03');
  assert.equal(parseSheetDate('2026-02-30'), null);
  assert.equal(parseSheetDate('날짜'), null);
});
