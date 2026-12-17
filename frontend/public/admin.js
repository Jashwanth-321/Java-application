// Kitchen dashboard: live order list, status updates and menu availability toggles.
(() => {
    const STATUSES = ['PENDING', 'PREPARING', 'READY', 'SERVED', 'CANCELLED'];
    const REFRESH_MS = 10000;
    const $ = (selector) => document.querySelector(selector);

    const rupees = (value) => `₹${Number(value).toLocaleString('en-IN', { maximumFractionDigits: 2 })}`;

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

    function renderStats(orders) {
        const count = (status) => orders.filter((o) => o.status === status).length;
        const revenue = orders
            .filter((o) => o.status !== 'CANCELLED')
            .reduce((sum, o) => sum + Number(o.total), 0);
        const stats = [
            ['Active', orders.filter((o) => !['SERVED', 'CANCELLED'].includes(o.status)).length],
            ['Pending', count('PENDING')],
            ['Preparing', count('PREPARING')],
            ['Ready', count('READY')],
            ['Revenue', rupees(revenue)],
        ];
        $('#stats').replaceChildren(...stats.map(([label, value]) => el('div', { class: 'stat' }, [
            el('span', { text: label }),
            el('strong', { text: String(value) }),
        ])));
    }

    function orderRow(order) {
        const statusSelect = el('select', {
            'aria-label': `Status for order ${order.id}`,
            onchange: async (event) => {
                try {
                    await api(`/orders/${order.id}/status`, {
                        method: 'PATCH',
                        body: JSON.stringify({ status: event.target.value }),
                    });
                    toast(`Order #${order.id} marked ${event.target.value}`);
                    loadOrders();
                } catch (err) {
                    toast(err.message, true);
                    loadOrders();
                }
            },
        }, STATUSES.map((status) => el('option', {
            value: status,
            text: status,
            ...(status === order.status ? { selected: 'selected' } : {}),
        })));

        return el('tr', {}, [
            el('td', { text: `#${order.id}` }),
            el('td', { text: new Date(order.createdAt).toLocaleTimeString('en-IN', { hour: '2-digit', minute: '2-digit' }) }),
            el('td', { text: order.customerName }),
            el('td', { text: order.tableNumber ? String(order.tableNumber) : '—' }),
            el('td', {}, order.items.map((item) => el('div', { text: `${item.quantity} × ${item.name}` }))),
            el('td', { text: rupees(order.total) }),
            el('td', {}, [
                el('span', { class: `badge ${order.status.toLowerCase()}`, text: order.status }),
                statusSelect,
            ]),
        ]);
    }

    async function loadOrders() {
        try {
            const orders = await api('/orders');
            renderStats(orders);
            $('#orders-body').replaceChildren(...(orders.length
                ? orders.map(orderRow)
                : [el('tr', {}, [el('td', { colspan: '7', class: 'empty', text: 'No orders yet.' })])]));
            $('#last-updated').textContent = `Updated ${new Date().toLocaleTimeString('en-IN')}`;
        } catch (err) {
            toast(`Could not load orders: ${err.message}`, true);
        }
    }

    async function loadMenu() {
        try {
            const items = await api('/menu');
            $('#menu-admin').replaceChildren(...items.map((item) => {
                const checkbox = el('input', {
                    type: 'checkbox',
                    class: 'toggle',
                    'aria-label': `Available: ${item.name}`,
                    onchange: async (event) => {
                        try {
                            await api(`/menu/${item.id}/availability`, {
                                method: 'PATCH',
                                body: JSON.stringify({ available: event.target.checked }),
                            });
                            loadMenu();
                        } catch (err) {
                            toast(err.message, true);
                            event.target.checked = !event.target.checked;
                        }
                    },
                });
                checkbox.checked = item.available;
                return el('div', { class: `menu-admin-item${item.available ? '' : ' unavailable'}` }, [
                    el('div', { class: 'label' }, [
                        el('span', { 'aria-hidden': 'true', text: item.emoji || '🍽️' }),
                        el('div', {}, [
                            el('strong', { text: item.name }),
                            el('div', { class: 'muted', text: `${item.category} · ${rupees(item.price)}` }),
                        ]),
                    ]),
                    checkbox,
                ]);
            }));
        } catch (err) {
            toast(`Could not load menu: ${err.message}`, true);
        }
    }

    loadOrders();
    loadMenu();
    setInterval(loadOrders, REFRESH_MS);
})();
