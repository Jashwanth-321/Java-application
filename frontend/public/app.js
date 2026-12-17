// Customer ordering page: browse menu, manage cart, place order.
(() => {
    const state = { menu: [], category: 'All', cart: new Map(), submitting: false };
    const $ = (selector) => document.querySelector(selector);

    const rupees = (value) => `₹${Number(value).toLocaleString('en-IN', { maximumFractionDigits: 2 })}`;

    // Builds elements with textContent (never innerHTML) so menu/user data cannot inject markup.
    function el(tag, props = {}, children = []) {
        const node = document.createElement(tag);
        for (const [key, value] of Object.entries(props)) {
            if (key === 'class') node.className = value;
            else if (key === 'text') node.textContent = value;
            else if (key.startsWith('on')) node.addEventListener(key.slice(2), value);
            else node.setAttribute(key, value);
        }
        node.append(...[].concat(children));
        return node;
    }

    async function api(path, options = {}) {
        const res = await fetch(`/api${path}`, {
            ...options,
            headers: { 'Content-Type': 'application/json' },
        });
        const data = res.status === 204 ? null : await res.json().catch(() => null);
        if (!res.ok) throw new Error((data && data.error) || `Request failed (${res.status})`);
        return data;
    }

    function toast(message, isError = false) {
        const node = $('#toast');
        node.textContent = message;
        node.className = `toast show${isError ? ' error' : ''}`;
        clearTimeout(toast.timer);
        toast.timer = setTimeout(() => (node.className = 'toast'), 3000);
    }

    function renderCategories() {
        const categories = ['All', ...new Set(state.menu.map((item) => item.category))];
        $('#categories').replaceChildren(...categories.map((category) => el('button', {
            type: 'button',
            role: 'tab',
            class: `chip${category === state.category ? ' active' : ''}`,
            text: category,
            onclick: () => {
                state.category = category;
                renderCategories();
                renderMenu();
            },
        })));
    }

    function renderMenu() {
        const items = state.menu.filter((item) => state.category === 'All' || item.category === state.category);
        if (items.length === 0) {
            $('#menu-grid').replaceChildren(el('p', { class: 'empty', text: 'No items available in this category.' }));
            return;
        }
        $('#menu-grid').replaceChildren(...items.map((item) => el('article', { class: 'card' }, [
            el('div', { class: 'card-emoji', 'aria-hidden': 'true', text: item.emoji || '🍽️' }),
            el('div', { class: 'card-body' }, [
                el('span', { class: 'tag', text: item.category }),
                el('h3', { text: item.name }),
                el('p', { class: 'muted', text: item.description || '' }),
                el('div', { class: 'card-foot' }, [
                    el('strong', { text: rupees(item.price) }),
                    el('button', {
                        type: 'button',
                        class: 'btn add small',
                        text: '+ Add',
                        onclick: () => changeQuantity(item.id, 1),
                    }),
                ]),
            ]),
        ])));
    }

    function changeQuantity(id, delta) {
        const next = (state.cart.get(id) || 0) + delta;
        if (next <= 0) state.cart.delete(id);
        else state.cart.set(id, Math.min(next, 50));
        renderCart();
    }

    function renderCart() {
        const lines = [...state.cart].map(([id, qty]) => ({
            item: state.menu.find((m) => m.id === id),
            qty,
        })).filter((line) => line.item);

        const total = lines.reduce((sum, line) => sum + Number(line.item.price) * line.qty, 0);

        if (lines.length === 0) {
            $('#cart-items').replaceChildren(el('p', { class: 'muted', text: 'Your cart is empty.' }));
        } else {
            $('#cart-items').replaceChildren(...lines.map(({ item, qty }) => el('div', { class: 'cart-line' }, [
                el('span', { class: 'name', text: item.name }),
                el('span', { class: 'price', text: rupees(Number(item.price) * qty) }),
                el('div', { class: 'qty' }, [
                    el('button', { type: 'button', 'aria-label': 'Decrease', text: '−', onclick: () => changeQuantity(item.id, -1) }),
                    el('span', { text: String(qty) }),
                    el('button', { type: 'button', 'aria-label': 'Increase', text: '+', onclick: () => changeQuantity(item.id, 1) }),
                ]),
            ])));
        }

        $('#cart-total').textContent = rupees(total);
        $('#place-order').disabled = lines.length === 0 || state.submitting;
    }

    async function loadMenu() {
        try {
            state.menu = (await api('/menu')).filter((item) => item.available);
            renderCategories();
            renderMenu();
        } catch (err) {
            $('#menu-grid').replaceChildren(el('p', { class: 'empty', text: `Could not load menu: ${err.message}` }));
        }
    }

    $('#order-form').addEventListener('submit', async (event) => {
        event.preventDefault();
        const form = event.currentTarget;
        const data = new FormData(form);
        const payload = {
            customerName: data.get('customerName'),
            items: [...state.cart].map(([menuItemId, quantity]) => ({ menuItemId, quantity })),
        };
        const table = data.get('tableNumber');
        if (table) payload.tableNumber = Number(table);

        state.submitting = true;
        renderCart();
        try {
            const order = await api('/orders', { method: 'POST', body: JSON.stringify(payload) });
            state.cart.clear();
            form.reset();
            toast(`Order #${order.id} placed! Total ${rupees(order.total)}`);
        } catch (err) {
            toast(err.message, true);
        } finally {
            state.submitting = false;
            renderCart();
        }
    });

    renderCart();
    loadMenu();
})();
