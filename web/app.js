/**
 * Nautilus 웹판 — 습관 기록만 한다.
 *
 * 화면은 habit.js, 기록이 담긴 스프레드시트는 sheet-store.js 가 맡는다.
 * 여기서는 로그인만 한다.
 */

import { SCOPE, openStore, setAccessToken } from './sheet-store.js';
import { createHabitView } from './habit.js';

const CLIENT_ID_KEY = 'nautilus_client_id';
const SHEET_ID_KEY = 'nautilus_sheet_id';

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
    $('settings').classList.toggle('hidden');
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
    scope: SCOPE,
    callback: (response) => {
      if (response.error) {
        setStatus(`로그인 실패: ${response.error}`, true);
        return;
      }
      setAccessToken(response.access_token);
      onSignedIn();
    },
  });

  show('login');
}

async function onSignedIn() {
  hide('login');
  setStatus('스프레드시트를 여는 중...');

  try {
    const store = await openStore(local.get(SHEET_ID_KEY));
    local.set(SHEET_ID_KEY, store.id);
    $('open-sheet').href = store.url;
    show('open-sheet');

    const view = createHabitView({ store, onStatus: setStatus });
    $('habit-host').replaceChildren(view.element);
    setStatus('');
    await view.reload();
  } catch (e) {
    setStatus(e.message, true);
    show('login');
  }
}

boot();
