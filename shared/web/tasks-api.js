/**
 * Google Tasks REST 래퍼.
 *
 * shared/ 안의 파일은 Tosker와 Nautilus 두 웹이 그대로 같이 쓴다.
 * 안드로이드 앱과도 같은 API, 같은 데이터를 본다.
 */

const TASKS_BASE = 'https://tasks.googleapis.com/tasks/v1';

let accessToken = null;

export function setAccessToken(token) {
  accessToken = token;
}

export function hasToken() {
  return Boolean(accessToken);
}

export function getAccessToken() {
  return accessToken;
}

export async function request(url, options = {}) {
  if (!accessToken) throw new Error('로그인이 필요합니다.');

  const res = await fetch(url, {
    ...options,
    headers: {
      Authorization: `Bearer ${accessToken}`,
      ...(options.headers || {}),
    },
  });

  if (res.status === 401) {
    accessToken = null;
    throw new Error('로그인이 만료되었습니다. 다시 로그인하세요.');
  }
  if (!res.ok) {
    let detail = '';
    try {
      const body = await res.json();
      detail = body?.error?.message || '';
    } catch (_) {
      /* 본문이 없을 수 있다 */
    }
    throw new Error(detail || `요청 실패 (${res.status})`);
  }
  if (res.status === 204) return null;
  return res.json();
}

/* ── 날짜 ─────────────────────────────────────────────── */

/** Google Tasks의 due 형식(UTC 자정)으로 변환 */
export function toDueStamp(date) {
  return `${dateKey(date)}T00:00:00.000Z`;
}

/** due 문자열에서 날짜(YYYY-MM-DD)만 뽑는다 */
export function dueDateKey(due) {
  if (!due) return null;
  return due.slice(0, 10);
}

export function dateKey(date) {
  const y = date.getFullYear();
  const m = String(date.getMonth() + 1).padStart(2, '0');
  const d = String(date.getDate()).padStart(2, '0');
  return `${y}-${m}-${d}`;
}

/* ── Tasks ────────────────────────────────────────────── */

export async function listTaskLists() {
  const data = await request(`${TASKS_BASE}/users/@me/lists?maxResults=100`);
  return (data.items || []).map((l) => ({ id: l.id, title: l.title }));
}

/** 한 목록의 할일을 전부 가져온다(페이지 넘김 포함) */
export async function listTasks(
  listId,
  { showCompleted = false, showHidden = false, dueMax = null } = {}
) {
  const out = [];
  let pageToken = null;
  do {
    const params = new URLSearchParams({
      showCompleted: String(showCompleted),
      showHidden: String(showHidden),
      maxResults: '100',
    });
    if (dueMax) params.set('dueMax', dueMax);
    if (pageToken) params.set('pageToken', pageToken);

    const data = await request(
      `${TASKS_BASE}/lists/${encodeURIComponent(listId)}/tasks?${params}`
    );
    out.push(...(data.items || []));
    pageToken = data.nextPageToken || null;
  } while (pageToken && out.length < 1000);
  return out;
}

export async function insertTask(listId, task) {
  return request(`${TASKS_BASE}/lists/${encodeURIComponent(listId)}/tasks`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(task),
  });
}

export async function patchTask(listId, taskId, patch) {
  return request(
    `${TASKS_BASE}/lists/${encodeURIComponent(listId)}/tasks/${encodeURIComponent(taskId)}`,
    {
      method: 'PATCH',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(patch),
    }
  );
}

export async function deleteTask(listId, taskId) {
  return request(
    `${TASKS_BASE}/lists/${encodeURIComponent(listId)}/tasks/${encodeURIComponent(taskId)}`,
    { method: 'DELETE' }
  );
}
