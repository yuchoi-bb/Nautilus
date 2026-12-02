/**
 * 습관 기록 화면 (웹).
 *
 * 안드로이드의 HabitController / HabitGridDialog 와 같은 규칙을 따른다.
 *  - 습관  = 그 목록에 있는 할일 제목(중복 제거), Tasks 목록 순서(position)대로
 *  - V(한 것)   = 완료 + 그 날짜
 *  - X(안 한 것) = 미완료 + 메모에 SKIP_MARKER
 *  - 빈칸        = 기록 없음
 *  - 칸을 누르면 빈칸 → V → X → 빈칸
 *  - 앞으로 올 날짜는 누를 수 없다
 *  - 토요일은 파랑, 일요일은 빨강
 *
 * Tosker 웹과 Nautilus 웹이 이 파일을 그대로 같이 쓴다.
 */

import * as api from './tasks-api.js';

/** "안 한 것(X)" 표시. 안드로이드와 같은 문자열이어야 한다. */
export const SKIP_MARKER = '[tosker:skip]';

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
 * @param {() => string} options.habitListId   습관을 담아 둔 Tasks 목록 id
 * @param {() => string} options.journalListId 한 줄 일기 목록 id (없으면 빈 문자열)
 * @param {(message: string, isError?: boolean) => void} [options.onStatus] 알림 표시
 * @returns {{ element: HTMLElement, reload: () => Promise<void> }}
 */
export function createHabitView({ habitListId, journalListId, onStatus = () => {} }) {
  const root = el('div', 'hb-root');
  let current = new Date();
  current = new Date(current.getFullYear(), current.getMonth(), 1);

  async function reload() {
    const listId = habitListId();
    root.replaceChildren();

    if (!listId) {
      root.append(el('p', 'hb-muted', '먼저 습관 목록을 지정하세요.'));
      return;
    }

    root.append(el('p', 'hb-muted', '불러오는 중...'));

    let tasks;
    try {
      tasks = await api.listTasks(listId, { showCompleted: true, showHidden: true });
    } catch (e) {
      root.replaceChildren();
      root.append(el('p', 'hb-error', e.message));
      return;
    }

    const year = current.getFullYear();
    const month = current.getMonth();
    const prefix = monthPrefix(year, month);
    const lastDay = new Date(year, month + 1, 0).getDate();

    // ── 습관 줄 ──
    // 제목별로 모으고, 지울 때 쓸 "정의"(날짜 없는 미완료)를 찾는다.
    const groups = new Map();
    tasks.forEach((t) => {
      const title = t.title?.trim();
      if (!title) return;
      if (!groups.has(title)) groups.set(title, []);
      groups.get(title).push(t);
    });

    const habits = [...groups.entries()]
      .map(([title, group]) => {
        const definition = group.find((t) => t.status !== 'completed' && !t.due);
        return { title, id: (definition || group[0]).id, position: definition?.position || '' };
      })
      // 줄 순서가 열 때마다 바뀌지 않게, Tasks 목록 순서를 그대로 따른다.
      .sort((a, b) => {
        const aHas = a.position ? 0 : 1;
        const bHas = b.position ? 0 : 1;
        if (aHas !== bHas) return aHas - bHas;
        if (a.position !== b.position) return a.position < b.position ? -1 : 1;
        return a.title.localeCompare(b.title);
      });

    // ── 기록 ──
    // 같은 이름·같은 날짜가 여럿이면 완료(V)를 우선한다.
    const marks = new Map();
    tasks.forEach((t) => {
      const title = t.title?.trim();
      const key = api.dueDateKey(t.due);
      if (!title || !key || !key.startsWith(prefix)) return;

      let state = null;
      if (t.status === 'completed') state = 'DONE';
      else if ((t.notes || '').includes(SKIP_MARKER)) state = 'SKIPPED';
      if (!state) return;

      const mapKey = `${title}|${key}`;
      if (marks.get(mapKey)?.state === 'DONE') return;
      marks.set(mapKey, { id: t.id, state });
    });

    root.replaceChildren();
    root.append(buildHeader());
    if (!habits.length) {
      root.append(
        el('p', 'hb-muted', '습관이 없습니다. 아래 버튼으로 추가하거나 Google Tasks의 습관 목록에 할일을 만드세요.')
      );
    } else {
      root.append(buildGrid(habits, marks, year, month, lastDay, listId));
    }
    root.append(buildAddButton(listId));
    root.append(el('hr'));
    root.append(await buildJournal(year, month, lastDay));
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

  function buildAddButton(listId) {
    const add = el('button', 'hb-secondary', '+ 습관 추가');
    add.onclick = async () => {
      const name = prompt('습관 이름');
      if (!name?.trim()) return;
      try {
        await api.insertTask(listId, { title: name.trim() });
        reload();
      } catch (e) {
        onStatus(e.message, true);
      }
    };
    return add;
  }

  function buildGrid(habits, marks, year, month, lastDay, listId) {
    const todayKey = api.dateKey(new Date());
    const wrap = el('div', 'hb-wrap');

    // 왼쪽 고정 열: 이름 + 달성 수
    const names = el('div', 'hb-names');
    names.append(el('div', 'hb-spacer'));
    habits.forEach((habit) => {
      const done = [...marks.entries()].filter(
        ([k, v]) => k.startsWith(`${habit.title}|`) && v.state === 'DONE'
      ).length;
      const cell = el('div', 'hb-name');
      cell.append(el('span', 'hb-name-text', habit.title));
      cell.append(el('span', 'hb-count', `${done}/${lastDay}`));
      // 길게 누르듯 — 웹에서는 더블클릭으로 이름 바꾸기/삭제
      cell.ondblclick = () => editHabit(habit.title, listId);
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
        const mark = marks.get(`${habit.title}|${key}`);
        const isFuture = key > todayKey;
        const cell = el(
          'button',
          `hb-cell${key === todayKey ? ' today' : ''}${isFuture ? ' future' : ''}`
        );
        if (mark?.state === 'DONE') {
          cell.textContent = 'V';
          cell.classList.add('done');
        } else if (mark?.state === 'SKIPPED') {
          cell.textContent = 'X';
          cell.classList.add('skipped');
        }
        // 아직 오지 않은 날은 체크할 수 없다.
        cell.disabled = isFuture;
        if (!isFuture) {
          cell.onclick = () => toggle(habit.title, key, mark, listId, cell);
        }
        row.append(cell);
      }
      days.append(row);
    });

    wrap.append(names, days);

    // 열면 1일이 아니라 오늘이 보이게 맞춘다.
    requestAnimationFrame(() => {
      const todayCell = days.querySelector('.hb-day-head.today');
      if (todayCell) {
        days.scrollLeft = Math.max(0, todayCell.offsetLeft - days.clientWidth / 2);
      }
    });
    return wrap;
  }

  /**
   * 빈칸 → V → X → 빈칸.
   *
   * 칸 하나는 (이름, 날짜) 하나를 뜻한다. 그런데 같은 이름·같은 날짜의 할일이
   * 여럿 있을 수 있어서, 누를 때 그것들을 모두 찾아 한꺼번에 맞춘다.
   * 하나만 고치면 남은 완료 항목 때문에 다시 V로 보인다.
   */
  async function toggle(title, key, mark, listId, cell) {
    const nextState = !mark ? 'DONE' : mark.state === 'DONE' ? 'SKIPPED' : null;
    cell.disabled = true;
    try {
      const all = await api.listTasks(listId, { showCompleted: true, showHidden: true });
      const matching = all.filter(
        (t) => t.title?.trim() === title && api.dueDateKey(t.due) === key
      );
      const stamp = `${key}T00:00:00.000Z`;

      if (nextState === null) {
        for (const t of matching) await api.deleteTask(listId, t.id);
      } else {
        const patch =
          nextState === 'DONE'
            ? { status: 'completed', completed: stamp, notes: '' }
            : { status: 'needsAction', completed: null, notes: SKIP_MARKER };
        if (!matching.length) {
          await api.insertTask(listId, { title, due: stamp, ...patch });
        } else {
          for (const t of matching) await api.patchTask(listId, t.id, patch);
        }
      }
      await reload();
    } catch (e) {
      onStatus(e.message, true);
      cell.disabled = false;
    }
  }

  /** 이름 바꾸기 / 삭제. 이름은 지난 기록까지 같이 바꿔야 매칭이 유지된다. */
  async function editHabit(title, listId) {
    const answer = prompt(`"${title}"\n\n새 이름을 적으면 이름이 바뀝니다.\n비워 두고 확인하면 삭제합니다.`, title);
    if (answer === null) return;
    const clean = answer.trim();

    try {
      const all = await api.listTasks(listId, { showCompleted: true, showHidden: true });
      const mine = all.filter((t) => t.title?.trim() === title);

      if (!clean) {
        const alsoRecords = confirm('지난 기록까지 모두 지울까요?\n확인: 전부 삭제 / 취소: 습관만 삭제');
        for (const t of mine) {
          if (alsoRecords || t.status !== 'completed') await api.deleteTask(listId, t.id);
        }
      } else if (clean !== title) {
        for (const t of mine) await api.patchTask(listId, t.id, { title: clean });
      }
      await reload();
    } catch (e) {
      onStatus(e.message, true);
    }
  }

  /* ── 한 줄 일기 ─────────────────────────────────────── */

  async function buildJournal(year, month, lastDay) {
    const wrap = el('div', 'hb-journal');
    wrap.append(el('b', null, '한 줄 일기'));

    const listId = journalListId();
    if (!listId) {
      wrap.append(el('p', 'hb-muted', '일기 목록을 지정하면 그날의 한 줄을 남길 수 있습니다.'));
      return wrap;
    }

    const prefix = monthPrefix(year, month);
    const entries = new Map();
    try {
      const tasks = await api.listTasks(listId, { showCompleted: true, showHidden: true });
      tasks.forEach((t) => {
        const key = api.dueDateKey(t.due);
        const text = t.title?.trim();
        if (!key || !text || !key.startsWith(prefix)) return;
        entries.set(key, { id: t.id, text });
      });
    } catch (e) {
      wrap.append(el('p', 'hb-error', e.message));
      return wrap;
    }

    const todayKey = api.dateKey(new Date());
    let picked = todayKey.startsWith(prefix) ? todayKey : `${prefix}-01`;

    const dayRow = el('div', 'hb-days hb-journal-days');
    const input = el('input', 'hb-input');
    input.type = 'text';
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

      input.placeholder = `${Number(picked.slice(5, 7))}월 ${Number(picked.slice(8, 10))}일 — 기억할 한 줄`;
      input.value = readDraft(picked) || entries.get(picked)?.text || '';

      written.replaceChildren();
      [...entries.entries()]
        .sort((a, b) => (a[0] < b[0] ? -1 : 1))
        .forEach(([key, entry]) => {
          const line = el('div', 'hb-written-line');
          line.append(el('span', `hb-written-day${weekendClass(key)}`, String(Number(key.slice(8, 10)))));
          line.append(el('span', null, entry.text));
          line.onclick = () => {
            picked = key;
            refresh();
          };
          written.append(line);
        });
    };

    saveBtn.onclick = async () => {
      const text = input.value.trim();
      const existing = entries.get(picked);
      saveBtn.disabled = true;
      try {
        if (!text && existing) {
          await api.deleteTask(listId, existing.id);
          entries.delete(picked);
        } else if (text && existing) {
          await api.patchTask(listId, existing.id, { title: text });
          entries.set(picked, { id: existing.id, text });
        } else if (text) {
          const made = await api.insertTask(listId, {
            title: text,
            due: `${picked}T00:00:00.000Z`,
          });
          entries.set(picked, { id: made.id, text });
        }
        writeDraft(picked, '');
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
