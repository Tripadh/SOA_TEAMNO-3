import { useEffect, useMemo, useState } from 'react';
import { api } from '../api';
import { useToast } from '../context/ToastContext';
import {
  STATUS_META,
  formatCurrency,
  formatDate,
  getCategoryMeta,
  getErrorMessage,
  stockLevel,
} from '../utils';
import EmptyState from '../components/EmptyState';
import Icon from '../components/Icons';
import Modal from '../components/Modal';
import { InlineSpinner, PageLoader } from '../components/Skeleton';

const EMPTY_FORM = {
  name: '',
  category: '',
  price: '',
  stockQuantity: '',
  prescriptionRequired: false,
};

const ORDER_STATUSES = ['PENDING', 'CONFIRMED', 'PROCESSING', 'SHIPPED', 'DELIVERED', 'CANCELLED'];
const ACTIVE_STATUSES = ['PENDING', 'CONFIRMED', 'PROCESSING', 'SHIPPED'];

export default function AdminPage() {
  const toast = useToast();

  const [medicines, setMedicines] = useState([]);
  const [orders, setOrders] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [tab, setTab] = useState('inventory');

  const [query, setQuery] = useState('');
  const [orderQuery, setOrderQuery] = useState('');

  const [editor, setEditor] = useState(null);
  const [form, setForm] = useState(EMPTY_FORM);
  const [saving, setSaving] = useState(false);

  const [stockTarget, setStockTarget] = useState(null);
  const [stockValue, setStockValue] = useState('');
  const [stockSaving, setStockSaving] = useState(false);

  const [updatingOrder, setUpdatingOrder] = useState(null);

  const load = async () => {
    setLoading(true);
    setError('');
    try {
      const [medicinesResponse, ordersResponse] = await Promise.all([
        api.get('/medicines'),
        api.get('/orders'),
      ]);
      setMedicines(Array.isArray(medicinesResponse.data) ? medicinesResponse.data : []);
      const orderList = Array.isArray(ordersResponse.data) ? ordersResponse.data : [];
      setOrders([...orderList].sort((a, b) => new Date(b.createdAt) - new Date(a.createdAt)));
    } catch (requestError) {
      setError(getErrorMessage(requestError, 'Could not load admin data.'));
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    load();
  }, []);

  const categories = useMemo(
    () => Array.from(new Set(medicines.map((medicine) => medicine.category))).sort(),
    [medicines],
  );

  const kpis = useMemo(() => {
    const units = medicines.reduce((total, medicine) => total + (medicine.stockQuantity || 0), 0);
    const lowStock = medicines.filter((medicine) => medicine.stockQuantity <= 20).length;
    const revenue = orders
      .filter((order) => order.orderStatus !== 'CANCELLED')
      .reduce((total, order) => total + Number(order.totalAmount || 0), 0);
    const active = orders.filter((order) => ACTIVE_STATUSES.includes(order.orderStatus)).length;
    return { units, lowStock, revenue, active };
  }, [medicines, orders]);

  const filteredMedicines = useMemo(() => {
    const needle = query.trim().toLowerCase();
    if (!needle) return medicines;
    return medicines.filter((medicine) =>
      `${medicine.name} ${medicine.category}`.toLowerCase().includes(needle),
    );
  }, [medicines, query]);

  const filteredOrders = useMemo(() => {
    const needle = orderQuery.trim().toLowerCase();
    if (!needle) return orders;
    return orders.filter((order) => {
      if (String(order.orderId).includes(needle)) return true;
      return order.items?.some((item) => item.medicineName.toLowerCase().includes(needle));
    });
  }, [orders, orderQuery]);

  const openCreate = () => {
    setForm(EMPTY_FORM);
    setEditor({ mode: 'create' });
  };

  const openEdit = (medicine) => {
    setForm({
      name: medicine.name,
      category: medicine.category,
      price: String(medicine.price),
      stockQuantity: String(medicine.stockQuantity),
      prescriptionRequired: Boolean(medicine.prescriptionRequired),
    });
    setEditor({ mode: 'edit', id: medicine.medicineId, name: medicine.name });
  };

  const saveMedicine = async () => {
    const payload = {
      name: form.name.trim(),
      category: form.category.trim(),
      price: Number(form.price),
      stockQuantity: Number(form.stockQuantity),
      prescriptionRequired: Boolean(form.prescriptionRequired),
    };

    if (!payload.name || !payload.category) {
      toast.error('Missing details', 'Name and category are required.');
      return;
    }
    if (!(payload.price > 0)) {
      toast.error('Invalid price', 'Price must be greater than zero.');
      return;
    }
    if (!Number.isInteger(payload.stockQuantity) || payload.stockQuantity < 0) {
      toast.error('Invalid stock', 'Stock must be a non-negative whole number.');
      return;
    }

    setSaving(true);
    try {
      if (editor.mode === 'create') {
        await api.post('/medicines', payload);
        toast.success('Medicine added', `${payload.name} is now in the catalog.`);
      } else {
        await api.put(`/medicines/${editor.id}`, payload);
        toast.success('Medicine updated', `${payload.name} was saved.`);
      }
      setEditor(null);
      await load();
    } catch (requestError) {
      toast.error('Could not save medicine', getErrorMessage(requestError));
    } finally {
      setSaving(false);
    }
  };

  const saveStock = async () => {
    const value = Number(stockValue);
    if (!Number.isInteger(value) || value < 0) {
      toast.error('Invalid stock', 'Enter a non-negative whole number.');
      return;
    }

    setStockSaving(true);
    try {
      await api.patch(`/medicines/${stockTarget.medicineId}/stock`, { stockQuantity: value });
      toast.success('Stock updated', `${stockTarget.name} now has ${value} units.`);
      setStockTarget(null);
      await load();
    } catch (requestError) {
      toast.error('Could not update stock', getErrorMessage(requestError));
    } finally {
      setStockSaving(false);
    }
  };

  const updateOrderStatus = async (order, status) => {
    if (status === order.orderStatus || updatingOrder) return;

    setUpdatingOrder(order.orderId);
    try {
      const { data } = await api.patch(`/orders/${order.orderId}/status`, { status });
      setOrders((previous) =>
        previous.map((entry) => (entry.orderId === data.orderId ? data : entry)),
      );
      toast.success(
        'Order updated',
        `Order #${order.orderId} → ${STATUS_META[status]?.label || status}`,
      );

      if (status === 'CANCELLED') {
        const { data: refreshedMedicines } = await api.get('/medicines');
        setMedicines(refreshedMedicines);
      }
    } catch (requestError) {
      toast.error('Could not update order', getErrorMessage(requestError));
    } finally {
      setUpdatingOrder(null);
    }
  };

  if (loading) {
    return (
      <div className="page">
        <PageLoader label="Loading admin console…" />
      </div>
    );
  }

  return (
    <div className="page">
      <div className="page-head with-actions">
        <div>
          <span className="eyebrow subtle">
            <Icon name="shield" size={14} /> Administrator
          </span>
          <h1 className="page-title">Admin console</h1>
          <p className="page-sub">Manage inventory and move orders through fulfilment.</p>
        </div>
        <div className="head-actions">
          <button className="btn btn-ghost btn-sm" onClick={load}>
            <Icon name="refresh" size={16} />
            Refresh
          </button>
          <button className="btn btn-primary btn-sm" onClick={openCreate}>
            <Icon name="plus" size={16} />
            Add medicine
          </button>
        </div>
      </div>

      {error ? (
        <EmptyState
          icon="⚠️"
          title="Admin data unavailable"
          message={error}
          action={
            <button className="btn btn-primary" onClick={load}>
              <Icon name="refresh" size={17} /> Try again
            </button>
          }
        />
      ) : (
        <>
          <div className="kpi-grid">
            <div className="kpi-card">
              <span className="stat-icon tone-mint">
                <Icon name="package" size={20} />
              </span>
              <div>
                <strong>{medicines.length}</strong>
                <span>Products</span>
              </div>
            </div>
            <div className="kpi-card">
              <span className="stat-icon tone-blue">
                <Icon name="check" size={20} />
              </span>
              <div>
                <strong>{kpis.units.toLocaleString('en-IN')}</strong>
                <span>Units in stock</span>
              </div>
            </div>
            <div className="kpi-card">
              <span className="stat-icon tone-amber">
                <Icon name="alert" size={20} />
              </span>
              <div>
                <strong>{kpis.lowStock}</strong>
                <span>Low stock</span>
              </div>
            </div>
            <div className="kpi-card">
              <span className="stat-icon tone-violet">
                <Icon name="trending" size={20} />
              </span>
              <div>
                <strong>{formatCurrency(kpis.revenue)}</strong>
                <span>Revenue</span>
              </div>
            </div>
            <div className="kpi-card">
              <span className="stat-icon tone-rose">
                <Icon name="truck" size={20} />
              </span>
              <div>
                <strong>{kpis.active}</strong>
                <span>Active orders</span>
              </div>
            </div>
            <div className="kpi-card">
              <span className="stat-icon tone-orange">
                <Icon name="users" size={20} />
              </span>
              <div>
                <strong>{orders.length}</strong>
                <span>Total orders</span>
              </div>
            </div>
          </div>

          <div className="admin-tabs">
            <button
              className={`tab${tab === 'inventory' ? ' active' : ''}`}
              onClick={() => setTab('inventory')}
            >
              <Icon name="package" size={16} />
              Inventory
              <span className="tab-count">{medicines.length}</span>
            </button>
            <button
              className={`tab${tab === 'orders' ? ' active' : ''}`}
              onClick={() => setTab('orders')}
            >
              <Icon name="truck" size={16} />
              Orders
              <span className="tab-count">{orders.length}</span>
            </button>
          </div>

          {tab === 'inventory' ? (
            <section className="table-panel">
              <div className="table-toolbar">
                <div className="search-box">
                  <Icon name="search" size={18} className="search-icon" />
                  <input
                    type="search"
                    value={query}
                    onChange={(event) => setQuery(event.target.value)}
                    placeholder="Search inventory…"
                    aria-label="Search inventory"
                  />
                </div>
                <span className="table-count">{filteredMedicines.length} products</span>
              </div>

              {filteredMedicines.length === 0 ? (
                <EmptyState
                  icon="💊"
                  title="No medicines found"
                  message="Add a medicine or adjust your search."
                  action={
                    <button className="btn btn-primary btn-sm" onClick={openCreate}>
                      <Icon name="plus" size={16} /> Add medicine
                    </button>
                  }
                />
              ) : (
                <div className="table-wrap">
                  <table className="data-table">
                    <thead>
                      <tr>
                        <th>Medicine</th>
                        <th>Category</th>
                        <th>Price</th>
                        <th>Stock</th>
                        <th>Rx</th>
                        <th aria-label="Actions" />
                      </tr>
                    </thead>
                    <tbody>
                      {filteredMedicines.map((medicine) => {
                        const meta = getCategoryMeta(medicine.category);
                        const stock = stockLevel(medicine.stockQuantity);
                        return (
                          <tr
                            key={medicine.medicineId}
                            className={medicine.stockQuantity <= 20 ? 'low-stock-row' : ''}
                          >
                            <td>
                              <div className="table-med">
                                <span className={`table-thumb tone-${meta.tone}`} aria-hidden="true">
                                  {meta.emoji}
                                </span>
                                <div>
                                  <strong>{medicine.name}</strong>
                                  <span>ID #{medicine.medicineId}</span>
                                </div>
                              </div>
                            </td>
                            <td>
                              <span className="category-tag">{medicine.category}</span>
                            </td>
                            <td className="strong-cell">{formatCurrency(medicine.price)}</td>
                            <td>
                              <div className="stock-cell">
                                <span className={`stock-label ${stock.className}`}>
                                  {medicine.stockQuantity} units
                                </span>
                                <div className="stock-bar tiny">
                                  <span
                                    className={`stock-fill ${stock.className}`}
                                    style={{ width: `${stock.percent}%` }}
                                  />
                                </div>
                              </div>
                            </td>
                            <td>
                              {medicine.prescriptionRequired ? (
                                <span className="rx-badge">Rx</span>
                              ) : (
                                <span className="muted">—</span>
                              )}
                            </td>
                            <td>
                              <div className="row-actions">
                                <button
                                  className="icon-btn"
                                  onClick={() => openEdit(medicine)}
                                  title="Edit medicine"
                                  aria-label={`Edit ${medicine.name}`}
                                >
                                  <Icon name="edit" size={17} />
                                </button>
                                <button
                                  className="icon-btn"
                                  onClick={() => {
                                    setStockTarget(medicine);
                                    setStockValue(String(medicine.stockQuantity));
                                  }}
                                  title="Update stock"
                                  aria-label={`Update stock for ${medicine.name}`}
                                >
                                  <Icon name="package" size={17} />
                                </button>
                              </div>
                            </td>
                          </tr>
                        );
                      })}
                    </tbody>
                  </table>
                </div>
              )}
            </section>
          ) : (
            <section className="table-panel">
              <div className="table-toolbar">
                <div className="search-box">
                  <Icon name="search" size={18} className="search-icon" />
                  <input
                    type="search"
                    value={orderQuery}
                    onChange={(event) => setOrderQuery(event.target.value)}
                    placeholder="Search orders…"
                    aria-label="Search orders"
                  />
                </div>
                <span className="table-count">{filteredOrders.length} orders</span>
              </div>

              {filteredOrders.length === 0 ? (
                <EmptyState
                  icon="📦"
                  title="No orders found"
                  message="Orders will appear here as customers check out."
                />
              ) : (
                <div className="table-wrap">
                  <table className="data-table">
                    <thead>
                      <tr>
                        <th>Order</th>
                        <th>Placed</th>
                        <th>Items</th>
                        <th>Total</th>
                        <th>Status</th>
                      </tr>
                    </thead>
                    <tbody>
                      {filteredOrders.map((order) => (
                        <tr key={order.orderId}>
                          <td>
                            <div className="table-med">
                              <span className="table-thumb tone-blue">
                                <Icon name="package" size={16} />
                              </span>
                              <div>
                                <strong>Order #{order.orderId}</strong>
                                <span>User #{order.userId}</span>
                              </div>
                            </div>
                          </td>
                          <td>{formatDate(order.createdAt, true)}</td>
                          <td>
                            {order.items?.reduce((total, item) => total + item.quantity, 0)} units
                          </td>
                          <td className="strong-cell">{formatCurrency(order.totalAmount)}</td>
                          <td>
                            <div className="status-select-wrap">
                              <select
                                className={`status-select status-${(STATUS_META[order.orderStatus] || {}).tone || 'pending'}`}
                                value={order.orderStatus}
                                disabled={updatingOrder === order.orderId}
                                onChange={(event) => updateOrderStatus(order, event.target.value)}
                                aria-label={`Status for order ${order.orderId}`}
                              >
                                {ORDER_STATUSES.map((status) => (
                                  <option key={status} value={status}>
                                    {STATUS_META[status].label}
                                  </option>
                                ))}
                              </select>
                              {updatingOrder === order.orderId && <InlineSpinner />}
                            </div>
                          </td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              )}
            </section>
          )}
        </>
      )}

      <Modal
        open={Boolean(editor)}
        onClose={() => setEditor(null)}
        title={editor?.mode === 'create' ? 'Add medicine' : 'Edit medicine'}
        subtitle={editor?.mode === 'create' ? 'Create a new catalog entry.' : editor?.name}
        footer={
          <div className="modal-actions">
            <button className="btn btn-ghost" onClick={() => setEditor(null)}>
              Cancel
            </button>
            <button className="btn btn-primary" onClick={saveMedicine} disabled={saving}>
              {saving ? <InlineSpinner /> : <Icon name="check" size={16} />}
              {saving ? 'Saving…' : 'Save medicine'}
            </button>
          </div>
        }
      >
        <div className="form-grid">
          <label className="field span-2">
            <span>Medicine name</span>
            <input
              value={form.name}
              onChange={(event) => setForm({ ...form, name: event.target.value })}
              placeholder="e.g. Paracetamol 500mg"
            />
          </label>
          <label className="field">
            <span>Category</span>
            <input
              list="admin-category-options"
              value={form.category}
              onChange={(event) => setForm({ ...form, category: event.target.value })}
              placeholder="e.g. Pain Relief"
            />
            <datalist id="admin-category-options">
              {categories.map((category) => (
                <option key={category} value={category} />
              ))}
            </datalist>
          </label>
          <label className="field">
            <span>Price (₹)</span>
            <input
              type="number"
              min="0.01"
              step="0.01"
              value={form.price}
              onChange={(event) => setForm({ ...form, price: event.target.value })}
              placeholder="25.50"
            />
          </label>
          <label className="field">
            <span>Stock quantity</span>
            <input
              type="number"
              min="0"
              step="1"
              value={form.stockQuantity}
              onChange={(event) => setForm({ ...form, stockQuantity: event.target.value })}
              placeholder="100"
            />
          </label>
          <label className="checkbox-field span-2">
            <input
              type="checkbox"
              checked={form.prescriptionRequired}
              onChange={(event) =>
                setForm({ ...form, prescriptionRequired: event.target.checked })
              }
            />
            <span>Prescription required for this medicine</span>
          </label>
        </div>
      </Modal>

      <Modal
        open={Boolean(stockTarget)}
        onClose={() => setStockTarget(null)}
        title="Update stock"
        subtitle={stockTarget ? `${stockTarget.name} · currently ${stockTarget.stockQuantity} units` : ''}
        size="sm"
        footer={
          <div className="modal-actions">
            <button className="btn btn-ghost" onClick={() => setStockTarget(null)}>
              Cancel
            </button>
            <button className="btn btn-primary" onClick={saveStock} disabled={stockSaving}>
              {stockSaving ? <InlineSpinner /> : <Icon name="check" size={16} />}
              {stockSaving ? 'Saving…' : 'Update stock'}
            </button>
          </div>
        }
      >
        <label className="field">
          <span>New stock quantity</span>
          <input
            type="number"
            min="0"
            step="1"
            value={stockValue}
            onChange={(event) => setStockValue(event.target.value)}
            autoFocus
          />
        </label>
        <p className="modal-text small">
          This sets the absolute stock level and is written through the medicine service.
        </p>
      </Modal>
    </div>
  );
}
