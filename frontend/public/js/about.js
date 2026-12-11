if (requireRole(...Object.keys(ROLE_NAMES))) {
  renderHeader('about');
  document.querySelector('#about').hidden = false;
}
