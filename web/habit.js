/**
 * 습관 기록 화면 (웹).
 *
 * 안드로이드의 HabitController / HabitGridDialog 와 같은 규칙을 따른다.
 *  - 칸을 누르면 빈칸 → V(한 것) → X(안 한 것) → 빈칸
 *  - 앞으로 올 날짜는 누를 수 없다
 *  - 토요일은 파랑, 일요일은 빨강
 */

import { dateKey, markKey } from './sheet-store.js';

const DRAFT_PREFIX = 'journal_draft_';

const el = (tag, className, text) => {
  const node = document.createElement(tag);
  if (className) node.className = className;
  if (text !== undefined) node.textContent = text;
  return node;
};

/** 토·일을 달력처럼 구분하기 위한 class */
function weekendClass(dateKey) {
  const day = new Date(`${dateKey}T00:00:00`).getDay();
  if (day === 0) return ' sun';
  if (day === 6) return ' sat';
  return '';
}

function monthPrefix(year, month) {
  return `${year}-${String(month + 1).padStart(2, '0')}`;
}

/**
 * 습관 기록 화면을 만들어 돌려준다.
 *
 * @param {object} options
 * @param {object} options.store sheet-store.js 의 openStore()가 준 시트
 * @param {(message: string, isError?: boolean) => void} [options.onStatus] 알림 표시
 * @returns {{ element: HTMLElement, reload: () => Promise<void> }}
 */
export function createHabitView({ store, onStatus = () => {} }) {
  const root = el('div', 'hb-root');
  let current = new Date();
  current = new Date(current.getFullYear(), current.getMonth(), 1);

  // 가장 나중에 부른 것만 화면에 올리기 위한 번호
  let request = 0;

  async function reload() {
    request += 1;
    const mine = request;
    if (!root.childElementCount) root.append(el('p', 'hb-muted', '불러오는 중...'));

    let data;
    try {
      data = await store.read();
    } catch (e) {
      if (mine === request) root.replaceChildren(buildHeader(), el('p', 'hb-error', e.message));
      return;
    }
    if (mine !== request) return;

    const { habits, marks, journal } = data;
    const year = current.getFullYear();
    const month = current.getMonth();
    const lastDay = new Date(year, month + 1, 0).getDate();
    const scrollLeft = root.querySelector('.hb-wrap .hb-days')?.scrollLeft;
    const sameMonth = root.dataset.month === monthPrefix(year, month);
    root.dataset.month = monthPrefix(year, month);

    root.replaceChildren(
      buildHeader(),
      habits.length
        ? buildGrid(habits, marks, year, month, lastDay, sameMonth ? scrollLeft : undefined)
        : el('p', 'hb-muted', '습관이 없습니다. 아래 버튼으로 추가하세요.'),
      buildAddButton(),
      el('hr'),
      buildJournal(journal, year, month, lastDay)
    );
  }

  function buildHeader() {
    const head = el('div', 'hb-head');
    const prev = el('button', 'hb-icon', '‹');
    prev.onclick = () => {
      current = new Date(current.getFullYear(), current.getMonth() - 1, 1);
      reload();
    };
    const next = el('button', 'hb-icon', '›');
    next.onclick = () => {
      current = new Date(current.getFullYear(), current.getMonth() + 1, 1);
      reload();
    };
    const label = el('b', null, `${current.getFullYear()}. ${current.getMonth() + 1}`);
    const refresh = el('button', 'hb-icon', '⟳');
    refresh.title = '새로고침';
    refresh.onclick = () => reload();
    head.append(prev, label, next, refresh);
    return head;
  }

  function buildAddButton() {
    const add = el('button', 'hb-secondary', '+ 습관 추가');
    add.onclick = async () => {
      const name = prompt('습관 이름');
      if (!name?.trim()) return;
      try {
        await store.addHabit(name.trim());
        reload();
      } catch (e) {
        onStatus(e.message, true);
      }
    };
    return add;
  }

  function buildGrid(habits, marks, year, month, lastDay, scrollLeft) {
    const todayKey = dateKey(new Date());
    const wrap = el('div', 'hb-wrap');

    // 왼쪽 고정 열: 이름 + 달성 수
    const names = el('div', 'hb-names');
    names.append(el('div', 'hb-spacer'));
    habits.forEach((habit) => {
      let done = 0;
      for (let d = 1; d <= lastDay; d += 1) {
        const key = `${monthPrefix(year, month)}-${String(d).padStart(2, '0')}`;
        if (marks.get(markKey(habit, key)) === 'V') done += 1;
      }
      const cell = el('div', 'hb-name');
      cell.append(el('span', 'hb-name-text', habit));
      cell.append(el('span', 'hb-count', `${done}/${lastDay}`));
      // 길게 누르듯 — 웹에서는 더블클릭으로 이름 바꾸기/삭제
      cell.ondblclick = () => editHabit(habit);
      cell.title = '더블클릭: 이름 바꾸기 / 삭제';
      names.append(cell);
    });

    // 오른쪽: 날짜 머리글 + 칸
    const days = el('div', 'hb-days');
    const headRow = el('div', 'hb-row');
    for (let d = 1; d <= lastDay; d += 1) {
      const key = `${monthPrefix(year, month)}-${String(d).padStart(2, '0')}`;
      const h = el('div', `hb-day-head${key === todayKey ? ' today' : ''}${weekendClass(key)}`, String(d));
      headRow.append(h);
    }
    days.append(headRow);

    habits.forEach((habit) => {
      const row = el('div', 'hb-row');
      for (let d = 1; d <= lastDay; d += 1) {
        const key = `${monthPrefix(year, month)}-${String(d).padStart(2, '0')}`;
        const mark = marks.get(markKey(habit, key));
        const isFuture = key > todayKey;
        const cell = el(
          'button',
          `hb-cell${key === todayKey ? ' today' : ''}${isFuture ? ' future' : ''}`
        );
        if (mark === 'V') {
          cell.textContent = 'V';
          cell.classList.add('done');
        } else if (mark === 'X') {
          cell.textContent = 'X';
          cell.classList.add('skipped');
        }
        // 아직 오지 않은 날은 체크할 수 없다.
        cell.disabled = isFuture;
        if (!isFuture) {
          cell.onclick = () => toggle(habit, key, mark, cell);
        }
        row.append(cell);
      }
      days.append(row);
    });

    wrap.append(names, days);

    // 열면 1일이 아니라 오늘이 보이게 맞춘다. 칸을 누른 뒤에는 보던 자리를 지킨다.
    requestAnimationFrame(() => {
      if (scrollLeft !== undefined) {
        days.scrollLeft = scrollLeft;
        return;
      }
      const todayCell = days.querySelector('.hb-day-head.today');
      if (todayCell) {
        days.scrollLeft = Math.max(0, todayCell.offsetLeft - days.clientWidth / 2);
      }
    });
    return wrap;
  }

  /** 빈칸 → V → X → 빈칸 */
  async function toggle(title, key, mark, cell) {
    cell.disabled = true;
    try {
      await store.setMark(title, key, !mark ? 'V' : mark === 'V' ? 'X' : '');
      await reload();
    } catch (e) {
      onStatus(e.message, true);
      cell.disabled = false;
    }
  }

  /** 이름 바꾸기 / 삭제. 이름은 지난 기록까지 같이 바뀐다. */
  async function editHabit(title) {
    const answer = prompt(`"${title}"\n\n새 이름을 적으면 이름이 바뀝니다.\n비워 두고 확인하면 삭제합니다.`, title);
    if (answer === null) return;
    const clean = answer.trim();

    try {
      if (!clean) {
        const alsoRecords = confirm('지난 기록까지 모두 지울까요?\n확인: 전부 삭제 / 취소: 습관만 삭제');
        await store.deleteHabit(title, alsoRecords);
      } else if (clean !== title) {
        await store.renameHabit(title, clean);
      }
      await reload();
    } catch (e) {
      onStatus(e.message, true);
    }
  }

  /* ── 한 줄 일기 ─────────────────────────────────────── */

  function buildJournal(journal, year, month, lastDay) {
    const wrap = el('div', 'hb-journal');
    wrap.append(el('b', null, '한 줄 일기'));

    const prefix = monthPrefix(year, month);
    const entries = new Map([...journal].filter(([key]) => key.startsWith(prefix)));

    const todayKey = dateKey(new Date());
    let picked = todayKey.startsWith(prefix) ? todayKey : `${prefix}-01`;

    const dayRow = el('div', 'hb-days hb-journal-days');
    // 이름은 한 줄 일기지만 엔터로 여러 줄을 쓸 수 있다.
    const input = el('textarea', 'hb-input');
    input.rows = 3;
    const saveBtn = el('button', 'hb-primary', '저장');
    const written = el('div', 'hb-written');

    // 저장을 누르지 않아도 글이 날아가지 않도록 기기에 바로 적어 둔다.
    const draftKey = (key) => `${DRAFT_PREFIX}${key}`;
    const readDraft = (key) => {
      try {
        return localStorage.getItem(draftKey(key)) || '';
      } catch (_) {
        return '';
      }
    };
    const writeDraft = (key, text) => {
      try {
        if (text) localStorage.setItem(draftKey(key), text);
        else localStorage.removeItem(draftKey(key));
      } catch (_) {
        /* 저장을 못 해도 쓰는 데는 지장 없다 */
      }
    };

    input.oninput = () => writeDraft(picked, input.value);

    const refresh = () => {
      dayRow.replaceChildren();
      const row = el('div', 'hb-row');
      for (let d = 1; d <= lastDay; d += 1) {
        const key = `${prefix}-${String(d).padStart(2, '0')}`;
        const btn = el(
          'button',
          `hb-cell${key === picked ? ' picked' : ''}${entries.has(key) ? ' written' : ''}${weekendClass(key)}`,
          String(d)
        );
        btn.onclick = () => {
          picked = key;
          refresh();
        };
        row.append(btn);
      }
      dayRow.append(row);

      input.placeholder = `${Number(picked.slice(5, 7))}월 ${Number(picked.slice(8, 10))}일 — 간단히 남기기`;
      input.value = readDraft(picked) || entries.get(picked) || '';

      written.replaceChildren();
      [...entries.entries()]
        .sort((a, b) => (a[0] < b[0] ? -1 : 1))
        .forEach(([key, text]) => {
          const line = el('div', 'hb-written-line');
          line.append(el('span', `hb-written-day${weekendClass(key)}`, String(Number(key.slice(8, 10)))));
          line.append(el('span', 'hb-written-text', text));
          line.onclick = () => {
            picked = key;
            refresh();
          };
          written.append(line);
        });
    };

    saveBtn.onclick = async () => {
      const text = input.value.trim();
      const date = picked;
      saveBtn.disabled = true;
      try {
        await store.saveJournal(date, text);
        if (text) entries.set(date, text);
        else entries.delete(date);
        writeDraft(date, '');
        refresh();
        input.focus();
      } catch (e) {
        onStatus(e.message, true);
      } finally {
        saveBtn.disabled = false;
      }
    };

    refresh();
    const editRow = el('div', 'hb-journal-edit');
    editRow.append(input, saveBtn);
    wrap.append(dayRow, editRow, written);
    return wrap;
  }

  return { element: root, reload };
}
