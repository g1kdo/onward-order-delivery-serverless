// Page wiring. Every value from the API or the user is shown with textContent, never as HTML.
import { completeSignIn, currentUser, initAuth, signIn, signOut } from './auth.js';
import { call, initApi, uploadPhoto } from './api.js';

const $ = (id) => document.getElementById(id);
const MAX_PHOTO_BYTES = 25 * 1024 * 1024;
let user;

start().catch((error) => show(error.message, true));

async function start() {
    const config = await (await fetch('config.json', { cache: 'no-store' })).json();
    initAuth(config);
    initApi(config);
    await completeSignIn();
    user = currentUser();

    $('sign-in').onclick = signIn;
    $('sign-out').onclick = signOut;
    $('sign-in').hidden = !!user;
    $('sign-out').hidden = !user;
    $('welcome').hidden = !!user;
    if (!user) return;

    $('who').textContent = `${user.email} · ${user.role}`;
    if (user.role === 'rider') {
        $('rider').hidden = false;
        $('refresh-deliveries').onclick = loadDeliveries;
        await loadDeliveries();
    } else {
        $('customer').hidden = false;
        $('add-item').onclick = addItemRow;
        $('order-form').onsubmit = placeOrder;
        $('refresh-orders').onclick = loadOrders;
        addItemRow();
        await loadOrders();
    }
}

// ---------- customers ----------
function addItemRow() {
    if (document.querySelectorAll('.item-row').length >= 20) return show('An order can have at most 20 items.', true);
    const row = $('item-row').content.firstElementChild.cloneNode(true);
    row.querySelector('.remove').onclick = () => row.remove();
    $('items').append(row);
}

async function placeOrder(event) {
    event.preventDefault();
    const items = [...document.querySelectorAll('.item-row')].map((row) => ({
        name: row.querySelector('.item-name').value.trim(),
        quantity: Number(row.querySelector('.item-qty').value),
    }));
    const address = $('address').value.trim();
    // Friendly early checks; the API validates everything again and is the one that counts
    if (!items.length || items.some((i) => !i.name || !Number.isInteger(i.quantity) || i.quantity < 1 || i.quantity > 99)) {
        return show('Each item needs a name and a quantity from 1 to 99.', true);
    }
    if (address.length < 5) return show('Please enter a delivery address.', true);
    await busy(event.submitter, async () => {
        const order = await call(user, 'POST', '/orders', { items, address });
        show(`Order placed (${order.orderId.slice(0, 8)}). Riders are being told.`);
        $('order-form').reset();
        $('items').replaceChildren();
        addItemRow();
        await loadOrders();
    });
}

async function loadOrders() {
    const { orders } = await call(user, 'GET', '/orders');
    $('orders').replaceChildren(...orders.map((o) => card([
        ['status', o.status, `status ${o.status}`],
        ['', `Order ${o.orderId.slice(0, 8)} · ${new Date(o.createdAt).toLocaleString()}`],
        ['', o.items.map((i) => `${i.quantity} × ${i.name}`).join(', ')],
        ['', `To: ${o.address}`],
    ])));
    if (!orders.length) $('orders').append(card([['', 'No orders yet.']]));
}

// ---------- riders ----------
async function loadDeliveries() {
    const { deliveries } = await call(user, 'GET', '/deliveries');
    $('deliveries').replaceChildren(...deliveries.map(deliveryCard));
    if (!deliveries.length) $('deliveries').append(card([['', 'No open deliveries right now.']]));
}

function deliveryCard(d) {
    const li = card([
        ['', `Order ${d.orderId.slice(0, 8)} · ${new Date(d.createdAt).toLocaleString()}`],
        ['', d.items.map((i) => `${i.quantity} × ${i.name}`).join(', ')],
        ['', `Deliver to: ${d.address}`],
    ]);
    const box = document.createElement('div');
    box.className = 'upload';
    const input = Object.assign(document.createElement('input'), { type: 'file', accept: 'image/jpeg,image/png' });
    const button = Object.assign(document.createElement('button'), { textContent: 'Upload photo and complete' });
    const progress = Object.assign(document.createElement('span'), { className: 'muted' });
    button.onclick = () => complete(d.orderId, input.files[0], button, progress);
    box.append(input, button, progress);
    li.append(box);
    return li;
}

async function complete(orderId, file, button, progress) {
    if (!file) return show('Choose a photo of the delivered parcel first.', true);
    if (!['image/jpeg', 'image/png'].includes(file.type)) return show('The photo must be a JPEG or PNG.', true);
    if (file.size > MAX_PHOTO_BYTES) return show('The photo must be 25 MB or smaller.', true);
    await busy(button, async () => {
        await uploadPhoto(user, orderId, file, (done, total) => { progress.textContent = `Uploaded ${done}/${total}`; });
        show('Delivery completed. The customer will get an email.');
        await loadDeliveries();
    });
}

// ---------- helpers ----------
function card(lines) {
    const li = document.createElement('li');
    for (const [kind, text, className] of lines) {
        const p = document.createElement('p');
        p.textContent = text;
        if (className) p.className = className;
        else if (kind) p.className = kind;
        li.append(p);
    }
    return li;
}

async function busy(button, work) {
    if (button) button.disabled = true;
    try {
        await work();
    } catch (error) {
        show(error.message, true);
    } finally {
        if (button) button.disabled = false;
    }
}

function show(text, isError = false) {
    $('message').textContent = text;
    $('message').className = isError ? 'error' : '';
    $('message').hidden = false;
}
