if (getSession()) location.href = homePage();

const form = document.getElementById('loginForm');
const errorBox = document.getElementById('error');
const infoBox = document.getElementById('info');
const submitBtn = document.getElementById('submitBtn');
const toggle = document.getElementById('toggleRegister');
let registering = false;

if (new URLSearchParams(location.search).has('expired')) {
  infoBox.textContent = 'Сессия истекла. Войдите снова.';
  infoBox.hidden = false;
}

function changeMode(value) {
  registering = value;
  document.getElementById('loginTitle').textContent = value ? 'Регистрация' : 'Вход';
  submitBtn.textContent = value ? 'Зарегистрироваться' : 'Войти';
  toggle.textContent = value ? 'Вернуться ко входу' : 'Создать аккаунт посетителя';
  form.password.minLength = value ? 8 : 0;
  form.password.autocomplete = value ? 'new-password' : 'current-password';
  errorBox.hidden = true;
}

toggle.onclick = () => { infoBox.hidden = true; changeMode(!registering); };

form.addEventListener('submit', async event => {
  event.preventDefault();
  errorBox.hidden = true;
  infoBox.hidden = true;
  const email = form.email.value.trim().toLowerCase();
  const body = {email,password:form.password.value};
  submitBtn.disabled = toggle.disabled = true;
  try {
    if (registering) {
      await api('/auth/register',{method:'POST',body});
      form.password.value = '';
      changeMode(false);
      infoBox.textContent = 'Аккаунт посетителя создан. Теперь войдите.';
      infoBox.hidden = false;
    } else {
      const auth = await api('/auth/login',{method:'POST',body});
      saveSession(auth,email);
      location.href = homePage();
    }
  } catch (error) {
    errorBox.textContent = !registering && (error.status === 401 || error.status === 403)
      ? 'Неверная почта или пароль' : error.message;
    errorBox.hidden = false;
  } finally { submitBtn.disabled = toggle.disabled = false; }
});
