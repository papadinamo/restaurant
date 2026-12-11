const sections = {
  restaurants: {title: 'Рестораны', write: ['SUPER_ADMIN'], columns: {name:'Название',address:'Адрес'},
    fields: [['name','Название'],['address','Адрес']]},
  dishes: {title: 'Меню', write: ['MANAGER'], columns: {restaurant:'Ресторан',name:'Блюдо',category:'Категория',price:'Цена'},
    fields: [['restaurantId','Ресторан','restaurant'],['name','Блюдо'],['category','Категория'],['price','Цена, ₽','decimal']]},
  tables: {title: 'Столики', write: ['SUPER_ADMIN','MANAGER'], columns: {restaurant:'Ресторан',number:'№ столика',seats:'Мест'},
    fields: [['restaurantId','Ресторан','restaurant'],['number','№ столика','integer'],['seats','Мест','integer']]},
  orders: {title: 'Заказы', read: ['VISITOR','MANAGER','WAITER'],
    columns: {id:'№',restaurant:'Ресторан',email:'Посетитель',created_at:'Создан',status:'Статус',total:'Сумма'}},
  reservations: {title: 'Бронирования', read: ['VISITOR','MANAGER'],
    columns: {id:'№',restaurant:'Ресторан',number:'Столик',starts_at:'Начало',ends_at:'Окончание',guests:'Гостей',status:'Статус'}},
  products: {title: 'Склад', read: ['MANAGER','STOCKKEEPER'], write: ['STOCKKEEPER'],
    columns: {restaurant:'Ресторан',name:'Продукт',quantity:'Остаток',unit:'Ед.'},
    fields: [['restaurantId','Ресторан','restaurant'],['name','Продукт'],['quantity','Остаток','stock'],['unit','Единица измерения']]},
  stats: {title: 'Статистика', read: ['SUPER_ADMIN','MANAGER']}
};

const statusLabels = {NEW:'Новый',ACCEPTED:'Принят',COMPLETED:'Выполнен',CANCELLED:'Отменён',CONFIRMED:'Подтверждена'};
const transitions = {
  orders: {NEW:['ACCEPTED','CANCELLED'],ACCEPTED:['COMPLETED','CANCELLED']},
  reservations: {NEW:['CONFIRMED','CANCELLED'],CONFIRMED:['CANCELLED']}
};
const $ = selector => document.querySelector(selector);
const actions = {ACCEPTED:'Принять',COMPLETED:'Завершить',CANCELLED:'Отменить',CONFIRMED:'Подтвердить'};
const money = new Intl.NumberFormat('ru-RU',{style:'currency',currency:'RUB'});
const dialog = $('#editor');
const cart = new Map();
let active;
let requestNumber = 0;

if (requireRole(...Object.keys(ROLE_NAMES))) {
  renderHeader('catalog');
  $('#workspace').hidden = false;
  window.addEventListener('hashchange', navigate);
  $('#filters').addEventListener('submit', event => { event.preventDefault(); load(); });
  navigate();
}

function navigate() {
  const available = Object.entries(sections).filter(([,section]) => !section.read || section.read.some(hasRole));
  const selected = available.find(([key]) => '#' + key === location.hash);
  active = selected ? selected[0] : 'dishes';
  $('#sections').replaceChildren(...available.map(([key,section]) => {
    const link = document.createElement('a');
    link.href = '#' + key;
    link.textContent = section.title;
    if (key === active) link.setAttribute('aria-current','page');
    return link;
  }));
  $('#pageTitle').textContent = sections[active].title;
  $('#filters').hidden = active !== 'dishes';
  $('#add').hidden = true;
  if (sections[active].write?.some(hasRole)) action('Добавить', () => edit(active));
  if (active === 'reservations' && hasRole('VISITOR')) action('Забронировать столик', book);
  load();
}

function action(label,run) {
  $('#add').hidden = false;
  $('#add').textContent = label;
  $('#add').onclick = () => execute(run);
}

async function load() {
  const latest = ++requestNumber;
  const section = active;
  const query = section === 'dishes' ? '?' + new URLSearchParams(new FormData($('#filters'))).toString() : '';
  const content = $('#content');
  $('#notice').hidden = true;
  content.textContent = 'Загрузка…';
  try {
    const rows = await api('/' + section + query.replace(/([?&])max=(?=&|$)/, ''));
    if (latest !== requestNumber) return;
    if (section === 'stats') {
      content.replaceChildren(statistics(rows));
      return;
    }
    const grid = table(sections[section].columns, rows, row => rowActions(section,row));
    content.replaceChildren(...(section === 'dishes' && hasRole('VISITOR') ? [cartPanel(),grid] : [grid]));
  } catch (error) {
    if (latest !== requestNumber) return;
    content.replaceChildren();
    showError(error);
  }
}

function table(columns, rows, controls) {
  const card = document.createElement('div');
  card.className = 'card table-scroll';
  if (!rows.length) {
    const empty = document.createElement('div');
    empty.className = 'table-empty';
    empty.textContent = 'Записей нет';
    card.append(empty);
    return card;
  }
  const grid = document.createElement('table');
  grid.className = 'table';
  const header = grid.createTHead().insertRow();
  for (const label of [...Object.values(columns), ...(controls ? ['Действия'] : [])]) {
    const cell = document.createElement('th');
    cell.scope = 'col';
    cell.textContent = label;
    header.append(cell);
  }
  const body = grid.createTBody();
  for (const row of rows) {
    const tr = body.insertRow();
    for (const key of Object.keys(columns)) tr.insertCell().textContent = format(key,row[key]);
    if (controls) tr.insertCell().append(...controls(row));
  }
  card.append(grid);
  return card;
}

function format(key, value) {
  if (value == null) return '—';
  if (['starts_at','ends_at','created_at'].includes(key)) return new Date(value).toLocaleString('ru-RU');
  if (['price','total','unit_price'].includes(key)) return money.format(value);
  return key === 'status' ? (statusLabels[value] || value) : String(value);
}

function button(label,run,style='btn-link') {
  const element = document.createElement('button');
  element.type = 'button';
  element.className = style;
  element.textContent = label;
  element.addEventListener('click', () => execute(run));
  return element;
}

function rowActions(section,row) {
  const buttons = [];
  if (sections[section].write?.some(hasRole)) {
    buttons.push(button('Изменить', () => edit(section,row)));
    buttons.push(button('Удалить', async () => {
      if (!await confirmDialog('Удалить выбранную запись?')) return;
      await api('/' + section + '/' + row.id, {method:'DELETE'});
      toast('Запись удалена');
      load();
    },'btn-link danger'));
  }
  if (section === 'dishes' && hasRole('VISITOR')) buttons.push(button('В заказ', () => addDish(row)));
  if (section === 'orders') buttons.push(button('Состав', async () => {
    const items = await api('/orders/' + row.id + '/items');
    openDialog('Заказ № ' + row.id);
    $('#save').hidden = true;
    $('#fields').append(table({dish_name:'Блюдо',quantity:'Кол-во',unit_price:'Цена'},items));
  }));
  const canChange = section === 'orders' && (hasRole('MANAGER') || hasRole('WAITER'))
    || section === 'reservations' && hasRole('MANAGER');
  if (canChange) for (const status of transitions[section][row.status] || []) {
    buttons.push(button(actions[status], async () => {
      await api('/' + section + '/' + row.id,{method:'PATCH',body:{status}});
      toast('Статус обновлён');
      load();
    }));
  }
  return buttons;
}

function openDialog(title) {
  $('#editorTitle').textContent = title;
  $('#fields').replaceChildren();
  $('#save').hidden = false;
  $('#editForm').onsubmit = null;
  dialog.showModal();
}

function field(name,label,type,value,options) {
  const wrapper = document.createElement('label');
  wrapper.className = 'field';
  wrapper.textContent = label;
  const input = document.createElement(options ? 'select' : 'input');
  input.name = name;
  input.className = 'input';
  input.required = true;
  if (options) {
    for (const option of options) input.add(new Option(option.label,option.id));
  } else {
    input.type = {integer:'number',decimal:'number',stock:'number',date:'datetime-local'}[type] || 'text';
    if (input.type === 'number') {
      input.min = {integer:1,decimal:0.01,stock:0}[type];
      input.step = {integer:1,decimal:0.01,stock:0.001}[type];
    }
  }
  if (value != null) input.value = value;
  wrapper.append(input);
  $('#fields').append(wrapper);
  return input;
}

async function edit(section,row) {
  const fields = sections[section].fields;
  const restaurants = fields.some(([, ,type]) => type === 'restaurant') ? await api('/restaurants') : [];
  openDialog(row ? 'Изменить запись' : 'Новая запись');
  for (const [name,label,type] of fields) {
    const value = name === 'restaurantId' ? row?.restaurant_id : row?.[name];
    const input = field(name,label,type,value,type === 'restaurant' ? restaurants.map(r => ({id:r.id,label:r.name})) : null);
    if (name === 'restaurantId' && row && section !== 'products') input.disabled = true;
  }
  submitDialog(async form => {
    const body = {};
    for (const [name,,type] of fields) {
      body[name] = ['restaurant','stock','integer','decimal'].includes(type) ? Number(form.elements[name].value) : form.elements[name].value;
    }
    await api('/' + section + (row ? '/' + row.id : ''),{method:row ? 'PUT' : 'POST',body});
    toast('Запись сохранена');
  });
}

async function book() {
  const tables = await api('/tables');
  if (!tables.length) throw new Error('В сети пока нет доступных для бронирования столиков');
  openDialog('Забронировать столик');
  field('tableId','Столик',null,null,tables.map(t => ({id:t.id,label:t.restaurant + ' · № ' + t.number + ' · мест: ' + t.seats})));
  field('startsAt','Начало по местному времени','date');
  field('endsAt','Окончание по местному времени','date');
  field('guests','Количество гостей','integer',2);
  submitDialog(async form => {
    await api('/reservations',{method:'POST',body:{
      tableId:Number(form.tableId.value),guests:Number(form.guests.value),
      startsAt:new Date(form.startsAt.value).toISOString(),endsAt:new Date(form.endsAt.value).toISOString()
    }});
    toast('Бронирование создано');
  });
}

function submitDialog(run) {
  const problem = document.createElement('p');
  problem.className = 'alert';
  problem.setAttribute('role','alert');
  problem.hidden = true;
  $('#fields').prepend(problem);
  $('#editForm').onsubmit = async event => {
    event.preventDefault();
    $('#save').disabled = true;
    problem.hidden = true;
    try {
      await run(event.target);
      dialog.close();
      load();
    } catch (error) {
      problem.textContent = error.message;
      problem.hidden = false;
    } finally { $('#save').disabled = false; }
  };
}

function addDish(row) {
  if (cart.size && [...cart.values()][0].row.restaurant_id !== row.restaurant_id) {
    throw new Error('В одном заказе можно выбрать блюда одного ресторана');
  }
  const quantity = (cart.get(row.id)?.quantity || 0) + 1;
  if (quantity > 100 || (!cart.has(row.id) && cart.size >= 30)) throw new Error('Достигнут лимит позиций заказа');
  cart.set(row.id,{row,quantity});
  $('#cart').replaceWith(cartPanel());
}

function cartPanel() {
  const panel = document.createElement('section');
  panel.className = 'card cart';
  panel.id = 'cart';
  if (!cart.size) { panel.hidden = true; return panel; }
  const title = document.createElement('h2');
  title.textContent = 'Ваш заказ';
  const items = document.createElement('ul');
  let total = 0;
  for (const [id,{row,quantity}] of cart) {
    const item = document.createElement('li');
    total += row.price * quantity;
    item.append(row.name + ' × ' + quantity,button('Убрать', () => {
      cart.delete(id);
      panel.replaceWith(cartPanel());
    }));
    items.append(item);
  }
  const checkout = button('Оформить · ' + money.format(total), async () => {
    checkout.disabled = true;
    try {
      const result = await api('/orders',{method:'POST',body:{
        items:[...cart].map(([dishId,{quantity}]) => ({dishId,quantity}))
      }});
      cart.clear();
      toast('Создан заказ № ' + result.id);
      location.hash = 'orders';
    } finally { checkout.disabled = false; }
  },'btn');
  panel.append(title,items,checkout);
  return panel;
}

function statistics(values) {
  const grid = document.createElement('dl');
  grid.className = 'stats';
  const metrics = {users:'Пользователи',orders:'Всего заказов',completed:'Выполнено заказов',
    average_minutes:'Среднее ожидание принятия, мин'};
  for (const [key,label] of Object.entries(metrics)) {
    const card = document.createElement('div');
    card.className = 'card';
    const term = document.createElement('dt');
    const value = document.createElement('dd');
    term.textContent = label;
    value.textContent = values[key] == null ? 'Пока нет данных' : new Intl.NumberFormat('ru-RU').format(values[key]);
    card.append(term,value);
    grid.append(card);
  }
  return grid;
}

function showError(error) {
  $('#notice').textContent = error.message;
  $('#notice').hidden = false;
}

async function execute(run) {
  try { await run(); } catch (error) { showError(error); }
}
