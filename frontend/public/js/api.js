// Общий код для всех страниц: хранение токена, запросы к API, шапка, модалки.

const API = '/api/v1';
const SESSION_KEY = 'restaurant_session';

// ---------- Сессия (токен из /auth/login) ----------

function getSession() {
  try {
    const s = JSON.parse(sessionStorage.getItem(SESSION_KEY));
    if (!s || !s.token) return null;
    if (Date.now() > s.expiresAt) { clearSession(); return null; }  // токен живёт 1 час
    return s;
  } catch { return null; }
}

function saveSession(auth, email) {
  sessionStorage.setItem(SESSION_KEY, JSON.stringify({
    token: auth.token,
    roles: auth.roles || [],              // например ["ROLE_ADMIN"]
    email,
    expiresAt: Date.now() + (auth.expiresIn || 3600) * 1000,
  }));
}

function clearSession() { sessionStorage.removeItem(SESSION_KEY); }

function hasRole(role) {
  const s = getSession();
  return !!s && s.roles.includes('ROLE_' + role);
}

// Общая рабочая область после входа.
function homePage() {
  return 'catalog.html';
}

// Пускаем на страницу, только если есть нужная роль
function requireRole(...roles) {
  const s = getSession();
  if (!s) { location.href = 'index.html'; return false; }
  if (!roles.some(hasRole)) { location.href = homePage(); return false; }
  return true;
}

function logout() { clearSession(); location.href = 'index.html'; }

// ---------- Запросы ----------

class ApiError extends Error {
  constructor(status, message) { super(message); this.status = status; }
}

async function api(path, { method = 'GET', body } = {}) {
  const headers = { 'Accept': 'application/json' };
  const s = getSession();
  if (s) headers['Authorization'] = 'Bearer ' + s.token;
  if (body !== undefined) headers['Content-Type'] = 'application/json';

  let res;
  try {
    res = await fetch(API + path, { method, headers, body: body !== undefined ? JSON.stringify(body) : undefined });
  } catch {
    throw new ApiError(0, 'Нет связи с сервером. Запущен ли DevServer?');
  }

  const text = await res.text();
  let data = null;
  try { data = text ? JSON.parse(text) : null; } catch { data = null; }

  if (res.ok) return data;

  // Токен протух или битый: выкидываем на логин
  if (res.status === 401 && s && !path.startsWith('/auth/')) {
    clearSession();
    location.href = 'index.html?expired=1';
  }

  const backendMsg = data && (data.message || data.error);
  const byStatus = {
    400: 'Проверьте заполнение полей',
    401: 'Нужно войти заново',
    403: 'Недостаточно прав для этого действия',
    404: 'Не найдено',
    500: 'Ошибка на сервере',
    502: 'Бэкенд не отвечает',
  };
  throw new ApiError(res.status, backendMsg || byStatus[res.status] || 'Ошибка ' + res.status);
}

// ---------- Интерфейс ----------

const ROLE_NAMES = { SUPER_ADMIN: 'Администратор', VISITOR: 'Посетитель', MANAGER: 'Менеджер', WAITER: 'Официант', STOCKKEEPER: 'Сотрудник склада', ADMIN: 'Архивная роль', TEACHER: 'Архивная роль' };

function roleName(r) { return ROLE_NAMES[r.replace('ROLE_', '')] || r; }

// Экранирование, чтобы данные из базы не превратились в HTML
function esc(v) {
  return String(v ?? '').replace(/[&<>"']/g, c =>
    ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
}

// Шапка: навигация по ролям + email + выход
function renderHeader(active) {
  const s = getSession();
  const links = [];
  links.push(['catalog.html', 'Рабочая область', 'catalog']);
  if (hasRole('SUPER_ADMIN')) links.push(['users.html', 'Пользователи', 'users']);

  links.push(['about.html', 'Об авторе', 'about']);
  document.getElementById('header').innerHTML = `
    <div class="header-inner">
      <a class="brand" href="${homePage()}"><span class="brand-mark">ТХ</span>Тёплый хлеб</a>
      <nav class="nav">
        ${links.map(([href, label, key]) =>
          `<a href="${href}" class="${key === active ? 'active' : ''}">${label}</a>`).join('')}
      </nav>
      <div class="user">
        <span class="user-email">${esc(s.email)}</span>
        <span class="badge">${s.roles.map(r => esc(roleName(r))).join(', ')}</span>
        <button class="btn btn-ghost" id="logoutBtn">Выйти</button>
      </div>
    </div>`;
  document.getElementById('logoutBtn').onclick = logout;
}

// Всплывающее уведомление внизу экрана
function toast(message, type = 'ok') {
  let box = document.getElementById('toasts');
  if (!box) { box = document.createElement('div'); box.id = 'toasts'; document.body.append(box); }
  const el = document.createElement('div');
  el.className = 'toast toast-' + type;
  el.textContent = message;
  box.append(el);
  setTimeout(() => el.remove(), 3500);
}

// Окно подтверждения на <dialog> вместо системного confirm()
function confirmDialog(text, okLabel = 'Удалить') {
  return new Promise(resolve => {
    const d = document.createElement('dialog');
    d.className = 'modal modal-sm';
    d.innerHTML = `
      <div class="modal-body"><p class="confirm-text">${esc(text)}</p></div>
      <div class="modal-actions">
        <button class="btn btn-ghost" value="no">Отмена</button>
        <button class="btn btn-danger" value="yes">${esc(okLabel)}</button>
      </div>`;
    d.querySelectorAll('button').forEach(b => b.onclick = () => d.close(b.value));
    d.onclose = () => { resolve(d.returnValue === 'yes'); d.remove(); };
    document.body.append(d);
    d.showModal();
  });
}

// Закрытие модалок по кнопкам с data-close и по клику на фон
document.addEventListener('click', e => {
  if (e.target.matches('[data-close]')) e.target.closest('dialog').close();
  if (e.target.tagName === 'DIALOG') e.target.close();
});
