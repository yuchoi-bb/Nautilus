/**
 * Nautilus 웹판 — 습관 기록만 한다.
 *
 * 격자와 한 줄 일기는 shared/ 의 공용 코드가 그린다.
 * Tosker 웹과 같은 파일이고, 같은 Google Tasks 데이터를 본다.
 */

import * as api from './shared/tasks-api.js';
import { createHabitView } from './shared/habit.js';

const SCOPES = ['https://www.googleapis.com/auth/tasks'];
const CLIENT_ID_KEY = 'nautilus_client_id';
// 목록 선택은 기기에 남긴다. 안드로이드 앱과 같은 이름을 쓴다.
const HABIT_LIST_KEY = 'habit_list_id';
const JOURNAL_LIST_KEY = 'journal_list_id';

const $ = (id) => document.getElementById(id);
const show = (id) => $(id).classList.remove('hidden');
const hide = (id) => $(id).classList.add('hidden');

const local = {
  get: (key) => {
    try {
      return localStorage.getItem(key) || '';
    } catch (_) {
      return '';
    }
  },
  set: (key, value) => {
    try {
      if (value) localStorage.setItem(key, value);
      else localStorage.removeItem(key);
    } catch (_) {
      /* 저장을 못 해도 그 세션 동안은 쓸 수 있다 */
    }
  },
};

const app = {
  tokenClient: null,
  taskLists: [],
  view: null,
};

function setStatus(message, isError = false) {
  const node = $('status');
  if (!message) {
    hide('status');
    return;
  }
  node.textContent = message;
  node.classList.toggle('error', isError);
  show('status');
}

function boot() {
  $('save-client-id').onclick = () => {
    const value = $('client-id').value.trim();
    if (!value) return;
    local.set(CLIENT_ID_KEY, value);
    hide('setup');
    initTokenClient();
  };
  $('sign-in').onclick = () => app.tokenClient?.requestAccessToken();
  $('open-settings').onclick = () => {
    $('pick-lists').classList.toggle('hidden');
  };

  const clientId = local.get(CLIENT_ID_KEY);
  if (!clientId) {
    show('setup');
    return;
  }
  $('client-id').value = clientId;
  initTokenClient();
}

function initTokenClient() {
  const clientId = local.get(CLIENT_ID_KEY);
  if (!window.google?.accounts?.oauth2) {
    // GSI 스크립트가 아직 안 왔으면 잠시 뒤에 다시 본다.
    setTimeout(initTokenClient, 300);
    return;
  }

  app.tokenClient = window.google.accounts.oauth2.initTokenClient({
    client_id: clientId,
    scope: SCOPES.join(' '),
    callback: (response) => {
      if (response.error) {
        setStatus(`로그인 실패: ${response.error}`, true);
        return;
      }
      api.setAccessToken(response.access_token);
      onSignedIn();
    },
  });

  show('login');
}

async function onSignedIn() {
  hide('login');
  setStatus('');

  try {
    app.taskLists = await api.listTaskLists();
  } catch (e) {
    setStatus(e.message, true);
    return;
  }

  renderListChips();

  // 습관 목록을 아직 안 골랐으면 고르는 화면을 먼저 보여준다.
  if (!local.get(HABIT_LIST_KEY)) show('pick-lists');

  app.view = createHabitView({
    habitListId: () => local.get(HABIT_LIST_KEY),
    journalListId: () => local.get(JOURNAL_LIST_KEY),
    onStatus: setStatus,
  });
  $('habit-host').replaceChildren(app.view.element);
  app.view.reload();
}

function renderListChips() {
  const build = (host, storageKey) => {
    host.replaceChildren();
    app.taskLists.forEach((list) => {
      const chip = document.createElement('button');
      chip.className = `chip${local.get(storageKey) === list.id ? ' on' : ''}`;
      chip.textContent = list.title;
      chip.onclick = () => {
        local.set(storageKey, local.get(storageKey) === list.id ? '' : list.id);
        renderListChips();
        app.view?.reload();
      };
      host.append(chip);
    });
  };
  build($('habit-chips'), HABIT_LIST_KEY);
  build($('journal-chips'), JOURNAL_LIST_KEY);
}

boot();
