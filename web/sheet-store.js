/**
 * Nautilus의 기록을 담는 Google 스프레드시트.
 *
 * 안드로이드의 com.nautilus.sheet.HabitSheet 와 같은 시트를 같은 규칙으로 쓴다.
 *  - 습관: 이름                (줄 차례가 곧 화면 차례)
 *  - 기록: 날짜 | 습관 | 상태   (V = 한 것, X = 안 한 것, 비어 있으면 빈칸)
 *  - 일기: 날짜 | 내용
 *
 * 줄을 지울 때는 칸만 비운다. 줄 자체를 없애면 아래 줄 번호가 밀려,
 * 폰과 웹에서 동시에 고칠 때 엉뚱한 줄을 건드릴 수 있다.
 */

const DRIVE = 'https://www.googleapis.com/drive/v3';
const SHEETS = 'https://sheets.googleapis.com/v4/spreadsheets';
const MIME = 'application/vnd.google-apps.spreadsheet';
const HEADERS = {
  습관: ['습관'],
  기록: ['날짜', '습관', '상태'],
  일기: ['날짜', '내용'],
};

/** 이 앱이 직접 만든 파일만 보고 쓰는 권한 */
export const SCOPE = 'https://www.googleapis.com/auth/drive.file';

let accessToken = null;

export function setAccessToken(token) {
  accessToken = token;
}

async function request(url, body) {
  if (!accessToken) throw new Error('로그인이 필요합니다. 새로고침한 뒤 다시 로그인하세요.');
  const res = await fetch(url, {
    method: body ? 'POST' : 'GET',
    headers: {
      Authorization: `Bearer ${accessToken}`,
      ...(body ? { 'Content-Type': 'application/json' } : {}),
    },
    body: body ? JSON.stringify(body) : undefined,
  });
  if (res.status === 401) {
    accessToken = null;
    throw new Error('로그인이 만료되었습니다. 새로고침한 뒤 다시 로그인하세요.');
  }
  if (!res.ok) {
    const detail = await res.json().catch(() => null);
    const error = new Error(detail?.error?.message || `요청 실패 (${res.status})`);
    error.status = res.status;
    throw error;
  }
  return res.json();
}

/* ── 날짜 ─────────────────────────────────────────────── */

export function dateKey(date) {
  const pad = (n) => String(n).padStart(2, '0');
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}`;
}

/** 사람이 시트에서 고친 "2026. 12. 3" 같은 모양도 "2026-12-03"으로 읽는다. */
export function parseSheetDate(text) {
  const m = /^\s*(\d{4})\D+(\d{1,2})\D+(\d{1,2})\D*$/.exec(text);
  if (!m) return null;
  const key = `${m[1]}-${m[2].padStart(2, '0')}-${m[3].padStart(2, '0')}`;
  const date = new Date(Number(m[1]), Number(m[2]) - 1, Number(m[3]));
  return dateKey(date) === key ? key : null;
}

/* ── 시트 찾기 / 만들기 ───────────────────────────────── */

/** 여럿이면 가장 먼저 만든 것. 그래야 모든 기기가 같은 시트를 고른다. */
async function find() {
  const params = new URLSearchParams({
    q: `properties has { key='nautilusData' and value='1' } and mimeType='${MIME}' and trashed=false`,
    orderBy: 'createdTime',
    pageSize: '1',
    fields: 'files(id)',
  });
  return (await request(`${DRIVE}/files?${params}`)).files?.[0]?.id;
}

/** 방금 만든 시트는 검색에 늦게 잡힐 수 있어 id로 한 번 더 확인한다. */
async function isAlive(id) {
  try {
    return !(await request(`${DRIVE}/files/${id}?fields=trashed`)).trashed;
  } catch (e) {
    if (e.status === 404) return false;
    throw e;
  }
}

async function create() {
  const made = await request(`${DRIVE}/files?fields=id`, {
    name: 'Nautilus',
    mimeType: MIME,
    properties: { nautilusData: '1' },
  });
  return made.id;
}

/** 빠진 탭을 머리글과 함께 만든다. 이미 있는 탭은 건드리지 않는다. */
async function ensureTabs(id) {
  const params = new URLSearchParams({ fields: 'sheets.properties(sheetId,title)' });
  const props = (await request(`${SHEETS}/${id}?${params}`)).sheets.map((s) => s.properties);
  const titles = props.map((p) => p.title);
  const missing = Object.keys(HEADERS).filter((t) => !titles.includes(t));
  if (!missing.length) return;

  const used = new Set(props.map((p) => p.sheetId || 0));
  const requests = missing.flatMap((title) => {
    let sheetId = 1;
    while (used.has(sheetId)) sheetId += 1;
    used.add(sheetId);
    return [
      {
        addSheet: {
          properties: {
            sheetId,
            title,
            gridProperties: { frozenRowCount: 1, rowCount: 1000, columnCount: 6 },
          },
        },
      },
      {
        updateCells: {
          start: { sheetId, rowIndex: 0, columnIndex: 0 },
          rows: [{ values: HEADERS[title].map((t) => ({ userEnteredValue: { stringValue: t } })) }],
          fields: 'userEnteredValue',
        },
      },
    ];
  });
  // 새로 만든 파일에 딸려 온 빈 기본 탭은 치운다.
  if (missing.length === Object.keys(HEADERS).length && props.length === 1) {
    requests.push({ deleteSheet: { sheetId: props[0].sheetId || 0 } });
  }
  await request(`${SHEETS}/${id}:batchUpdate`, { requests });
}

/**
 * Nautilus 시트를 찾고, 없으면 만든다.
 * @param {string} knownId 이 브라우저에서 지난번에 쓴 시트
 */
export async function openStore(knownId) {
  const id = (await find()) || (knownId && (await isAlive(knownId)) ? knownId : await create());
  await ensureTabs(id);
  return createStore(id);
}

/* ── 읽고 쓰기 ────────────────────────────────────────── */

function createStore(id) {
  /** 머리글을 뺀 줄들. number는 시트에 보이는 줄 번호 그대로다. */
  async function readTabs(...tabs) {
    const params = new URLSearchParams(tabs.map((t) => ['ranges', `'${t}'!A2:C`]));
    const { valueRanges } = await request(`${SHEETS}/${id}/values:batchGet?${params}`);
    return valueRanges.map((range) =>
      (range.values || []).map((cells, i) => ({
        number: i + 2,
        cells: [0, 1, 2].map((c) => String(cells[c] ?? '').trim()),
      }))
    );
  }

  /** 여러 곳을 한 요청으로 고친다. RAW라서 "=..."도 수식이 되지 않는다. */
  const write = (updates) =>
    request(`${SHEETS}/${id}/values:batchUpdate`, {
      valueInputOption: 'RAW',
      data: updates.map(([range, values]) => ({ range, values })),
    });

  const append = (tab, cells) =>
    request(
      `${SHEETS}/${id}/values/${encodeURIComponent(`'${tab}'!A:C`)}:append` +
        '?valueInputOption=RAW&insertDataOption=INSERT_ROWS',
      { values: [cells] }
    );

  const habitNames = (rows) => [...new Set(rows.map((r) => r.cells[0]).filter(Boolean))];

  /** 습관 열 전체를 새로 쓴다. 줄어든 만큼은 빈칸으로 덮는다. */
  const habitColumn = (names, before) => {
    const size = Math.max(names.length, before.length, 1);
    return [`'습관'!A2:A${size + 1}`, Array.from({ length: size }, (_, i) => [names[i] ?? ''])];
  };

  // 누른 차례대로 하나씩 한다. 같은 칸을 빠르게 두 번 눌러도 줄이 두 개 생기지 않는다.
  let queue = Promise.resolve();
  const inOrder = (work) => (...args) => {
    const result = queue.then(() => work(...args));
    queue = result.catch(() => {});
    return result;
  };

  return {
    id,
    url: `https://docs.google.com/spreadsheets/d/${id}/edit`,

    /** @returns {{habits: string[], marks: Map<string, 'V'|'X'>, journal: Map<string, string>}} marks의 열쇠는 markKey() */
    read: inOrder(async () => {
      const [habitRows, markRows, journalRows] = await readTabs('습관', '기록', '일기');
      const marks = new Map();
      markRows.forEach(({ cells: [day, title, symbol] }) => {
        const date = parseSheetDate(day);
        const state = symbol.toUpperCase();
        if (!date || !title || (state !== 'V' && state !== 'X')) return;
        // 같은 칸이 여러 줄이면 한 것(V)을 우선한다.
        const key = markKey(title, date);
        if (marks.get(key) !== 'V') marks.set(key, state);
      });
      const journal = new Map();
      journalRows.forEach(({ cells: [day, text] }) => {
        const date = parseSheetDate(day);
        if (date && text) journal.set(date, text);
      });
      return { habits: habitNames(habitRows), marks, journal };
    }),

    /** 칸 하나를 'V' / 'X' / ''(빈칸)로 맞춘다. */
    setMark: inOrder(async (title, date, symbol) => {
      const [rows] = await readTabs('기록');
      const matching = rows.filter((r) => r.cells[1] === title && parseSheetDate(r.cells[0]) === date);
      if (matching.length) await write(matching.map((r) => [`'기록'!C${r.number}`, [[symbol]]]));
      else if (symbol) await append('기록', [date, title, symbol]);
    }),

    addHabit: inOrder(async (title) => {
      const [rows] = await readTabs('습관');
      if (!habitNames(rows).includes(title)) await append('습관', [title]);
    }),

    /** 이름은 기록과 이어져 있으므로 지난 기록까지 한 번에 바꾼다. */
    renameHabit: inOrder(async (oldTitle, newTitle) => {
      const [habitRows, markRows] = await readTabs('습관', '기록');
      const names = [...new Set(habitNames(habitRows).map((n) => (n === oldTitle ? newTitle : n)))];
      await write([
        habitColumn(names, habitRows),
        ...markRows
          .filter((r) => r.cells[1] === oldTitle)
          .map((r) => [`'기록'!B${r.number}`, [[newTitle]]]),
      ]);
    }),

    deleteHabit: inOrder(async (title, alsoRecords) => {
      const [habitRows, markRows] = await readTabs('습관', '기록');
      const records = alsoRecords ? markRows.filter((r) => r.cells[1] === title) : [];
      await write([
        habitColumn(habitNames(habitRows).filter((n) => n !== title), habitRows),
        ...records.map((r) => [`'기록'!A${r.number}:C${r.number}`, [['', '', '']]]),
      ]);
    }),

    /** 그날의 한 줄 일기를 적는다. 빈 글이면 지운다. */
    saveJournal: inOrder(async (date, text) => {
      const [rows] = await readTabs('일기');
      const matching = rows.filter((r) => parseSheetDate(r.cells[0]) === date);
      if (matching.length) await write(matching.map((r) => [`'일기'!B${r.number}`, [[text]]]));
      else if (text) await append('일기', [date, text]);
    }),
  };
}

export const markKey = (title, date) => `${date}|${title}`;
