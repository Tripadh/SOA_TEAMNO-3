import { useEffect, useMemo, useState } from 'react';
import { useNavigate, useSearchParams } from 'react-router-dom';
import { api } from '../api';
import { useCart } from '../context/CartContext';
import { useToast } from '../context/ToastContext';
import {
  DELIVERY_FLOW,
  ORDER_FLOW,
  STATUS_META,
  canCancel,
  formatCurrency,
  formatDate,
  getCategoryMeta,
  getErrorMessage,
} from '../utils';
import EmptyState from '../components/EmptyState';
import Icon from '../components/Icons';
import Modal from '../components/Modal';
import StatusBadge from '../components/StatusBadge';
import { InlineSpinner, PageLoader } from '../components/Skeleton';

const FILTERS = [
  { key: 'all', label: 'All orders' },
  { key: 'active', label: 'Active' },
  { key: 'delivered', label: 'Delivered' },
  { key: 'cancelled', label: 'Cancelled' },
];

const ACTIVE_STATUSES = [
  'PENDING',
  'PAYMENT_PENDING',
  'PAID',
  'CONFIRMED',
  'PROCESSING',
  'PACKED',
  'SHIPPED',
  'OUT_FOR_DELIVERY',
];

function statusMatch(order, filterKey) {
  if (filterKey === 'active') return ACTIVE_STATUSES.includes(order.orderStatus);
  if (filterKey === 'delivered') return order.orderStatus === 'DELIVERED';
  if (filterKey === 'cancelled') return order.orderStatus === 'CANCELLED';
  return true;
}

export default function OrdersPage() {
  const { addItem } = useCart();
  const toast = useToast();
  const navigate = useNavigate();
  const [searchParams, setSearchParams] = useSearchParams();
  const confirmedOrderId = searchParams.get('confirmed');

  const [orders, setOrders] = useState([]);
  const [medicines, setMedicines] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [refreshing, setRefreshing] = useState(false);
  const [filter, setFilter] = useState('all');
  const [query, setQuery] = useState('');
  const [selected, setSelected] = useState(null);
  const [selectedPayment, setSelectedPayment] = useState(null);
  const [selectedDelivery, setSelectedDelivery] = useState(null);
  const [detailLoading, setDetailLoading] = useState(false);
  const [payingOrderId, setPayingOrderId] = useState(null);
  const [cancelTarget, setCancelTarget] = useState(null);
  const [cancelling, setCancelling] = useState(false);

  const loadData = async (silent = false) => {
    if (silent) setRefreshing(true);
    else setLoading(true);
    setError('');

    try {
      const [ordersResult, medicinesResult] = await Promise.allSettled([
        api.get('/orders/my'),
        api.get('/medicines'),
      ]);

      if (ordersResult.status === 'rejected') throw ordersResult.reason;

      const orderList = Array.isArray(ordersResult.value.data) ? ordersResult.value.data : [];
      setOrders(
        [...orderList].sort((a, b) => new Date(b.createdAt) - new Date(a.createdAt)),
      );

      if (medicinesResult.status === 'fulfilled') {
        setMedicines(Array.isArray(medicinesResult.value.data) ? medicinesResult.value.data : []);
      }
    } catch (requestError) {
      setError(getErrorMessage(requestError, 'Could not load your orders.'));
    } finally {
      setLoading(false);
      setRefreshing(false);
    }
  };

  useEffect(() => {
    loadData();
  }, []);

  const categoryLookup = useMemo(() => {
    const map = new Map();
    medicines.forEach((medicine) => map.set(medicine.medicineId, medicine));
    return map;
  }, [medicines]);

  const stats = useMemo(() => {
    const active = orders.filter((order) => ACTIVE_STATUSES.includes(order.orderStatus)).length;
    const delivered = orders.filter((order) => order.orderStatus === 'DELIVERED').length;
    const spent = orders
      .filter((order) => order.orderStatus !== 'CANCELLED')
      .reduce((total, order) => total + Number(order.totalAmount || 0), 0);
    return { active, delivered, spent };
  }, [orders]);

  const counts = useMemo(
    () => ({
      all: orders.length,
      active: orders.filter((order) => statusMatch(order, 'active')).length,
      delivered: orders.filter((order) => statusMatch(order, 'delivered')).length,
      cancelled: orders.filter((order) => statusMatch(order, 'cancelled')).length,
    }),
    [orders],
  );

  const filteredOrders = useMemo(() => {
    const needle = query.trim().toLowerCase();
    return orders.filter((order) => {
      if (!statusMatch(order, filter)) return false;
      if (!needle) return true;
      if (String(order.orderId).includes(needle)) return true;
      return order.items?.some((item) => item.medicineName.toLowerCase().includes(needle));
    });
  }, [orders, filter, query]);

  const handleReorder = (order) => {
    const added = [];
    const unavailable = [];

    order.items?.forEach((item) => {
      const medicine = categoryLookup.get(item.medicineId);
      if (!medicine || medicine.stockQuantity <= 0) {
        unavailable.push(item.medicineName);
        return;
      }
      addItem(medicine, Math.min(item.quantity, medicine.stockQuantity));
      added.push(item.medicineName);
    });

    if (added.length > 0) {
      toast.success('Added to cart', `${added.length} item${added.length === 1 ? '' : 's'} from order #${order.orderId}.`);
      navigate('/cart');
    }
    if (unavailable.length > 0) {
      toast.error('Some items unavailable', unavailable.join(', '));
    }
  };

  const confirmCancel = async () => {
    if (!cancelTarget) return;
    setCancelling(true);
    try {
      const { data } = await api.post(`/orders/${cancelTarget.orderId}/cancel`);
      setOrders((previous) =>
        previous.map((order) => (order.orderId === data.orderId ? data : order)),
      );
      setSelected((current) => (current?.orderId === data.orderId ? data : current));
      toast.success('Order cancelled', `Order #${data.orderId} was cancelled and stock was restored.`);
      setCancelTarget(null);
    } catch (requestError) {
      toast.error('Could not cancel order', getErrorMessage(requestError));
    } finally {
      setCancelling(false);
    }
  };

  const openOrderDetails = async (order) => {
    setSelected(order);
    setSelectedPayment(null);
    setSelectedDelivery(null);
    setDetailLoading(true);
    try {
      const [payRes, delRes] = await Promise.allSettled([
        api.get(`/payments/order/${order.orderId}`),
        api.get(`/deliveries/order/${order.orderId}`),
      ]);
      if (payRes.status === 'fulfilled') setSelectedPayment(payRes.value.data);
      if (delRes.status === 'fulfilled') setSelectedDelivery(delRes.value.data);
    } finally {
      setDetailLoading(false);
    }
  };

  const handlePayNow = async (order) => {
    if (payingOrderId) return;
    setPayingOrderId(order.orderId);
    try {
      const { data: paymentData } = await api.post('/payments/initiate', { orderId: order.orderId });
      if (!window.Razorpay || !paymentData?.gatewayKeyId || !paymentData?.gatewayOrderId) {
        toast.info('Payment initiated', `Gateway order ${paymentData.gatewayOrderId || 'created'}.`);
        return;
      }
      const rzp = new window.Razorpay({
        key: paymentData.gatewayKeyId,
        amount: Math.round(Number(paymentData.amount) * 100),
        currency: paymentData.currency || 'INR',
        name: 'Apothecary Express',
        description: `Order #${order.orderId}`,
        order_id: paymentData.gatewayOrderId,
        handler: async (response) => {
          try {
            await api.post('/payments/verify', {
              orderId: order.orderId,
              gatewayOrderId: response.razorpay_order_id,
              gatewayPaymentId: response.razorpay_payment_id,
              gatewaySignature: response.razorpay_signature,
            });
            toast.success('Payment verified', `Order #${order.orderId} is now paid.`);
            await loadData(true);
            if (selected?.orderId === order.orderId) openOrderDetails({ ...order, paymentStatus: 'SUCCESS', orderStatus: 'PAID' });
          } catch (err) {
            toast.error('Verification failed', getErrorMessage(err));
          }
        },
        modal: {
          ondismiss: () => {
            toast.info('Payment pending', 'You can complete payment anytime from My Orders.');
          },
        },
      });
      rzp.on('payment.failed', async (failure) => {
        try {
          await api.post(`/payments/${order.orderId}/fail`, {
            reason: failure?.error?.description || 'Payment failed',
          });
          await loadData(true);
        } catch {
          // Ignore secondary error
        }
        toast.error('Payment failed', failure?.error?.description || 'Stock was restored.');
      });
      rzp.open();
    } catch (err) {
      toast.error('Could not start payment', getErrorMessage(err));
    } finally {
      setPayingOrderId(null);
    }
  };

  const renderTimeline = (order) => {
    const currentIndex = ORDER_FLOW.indexOf(order.orderStatus);

    return (
      <div className="timeline">
        {ORDER_FLOW.map((step, index) => {
          const state = index < currentIndex ? 'done' : index === currentIndex ? 'current' : '';
          return (
            <div className={`timeline-step ${state}`} key={step}>
              <span className="timeline-dot">
                {state === 'done' ? <Icon name="check" size={11} strokeWidth={3} /> : null}
              </span>
              <span className="timeline-label">{STATUS_META[step].label}</span>
            </div>
          );
        })}
      </div>
    );
  };

  if (loading) {
    return (
      <div className="page">
        <PageLoader label="Loading your orders…" />
      </div>
    );
  }

  return (
    <div className="page">
      <div className="page-head with-actions">
        <div>
          <h1 className="page-title">My orders</h1>
          <p className="page-sub">Track fulfilment, cancel early orders, and reorder in one tap.</p>
        </div>
        <div className="head-actions">
          <div className="search-box">
            <Icon name="search" size={18} className="search-icon" />
            <input
              type="search"
              value={query}
              onChange={(event) => setQuery(event.target.value)}
              placeholder="Search order or medicine…"
              aria-label="Search orders"
            />
          </div>
          <button
            className="icon-btn"
            onClick={() => loadData(true)}
            title="Refresh orders"
            aria-label="Refresh orders"
            disabled={refreshing}
          >
            {refreshing ? <InlineSpinner /> : <Icon name="refresh" size={18} />}
          </button>
        </div>
      </div>

      {confirmedOrderId && (
        <div
          className="cancelled-banner"
          style={{
            background: 'var(--bg-soft, #eefaf3)',
            borderColor: 'var(--accent, #16a34a)',
            color: 'var(--text, #14532d)',
            marginBottom: '1rem',
            justifyContent: 'space-between',
          }}
        >
          <span style={{ display: 'flex', alignItems: 'center', gap: '0.5rem' }}>
            <Icon name="check" size={16} />
            <strong>Order #{confirmedOrderId} confirmed!</strong> Payment is verified and your order is queued for fulfillment.
          </span>
          <button
            className="btn btn-ghost btn-sm"
            onClick={() => {
              searchParams.delete('confirmed');
              setSearchParams(searchParams, { replace: true });
            }}
          >
            Dismiss
          </button>
        </div>
      )}

      {error ? (
        <EmptyState
          icon="⚠️"
          title="Could not load orders"
          message={error}
          action={
            <button className="btn btn-primary" onClick={() => loadData()}>
              <Icon name="refresh" size={17} /> Try again
            </button>
          }
        />
      ) : (
        <>
          <div className="stat-grid">
            <div className="stat-card">
              <span className="stat-icon tone-mint">
                <Icon name="package" size={20} />
              </span>
              <div>
                <strong>{orders.length}</strong>
                <span>Total orders</span>
              </div>
            </div>
            <div className="stat-card">
              <span className="stat-icon tone-blue">
                <Icon name="truck" size={20} />
              </span>
              <div>
                <strong>{stats.active}</strong>
                <span>Active orders</span>
              </div>
            </div>
            <div className="stat-card">
              <span className="stat-icon tone-lime">
                <Icon name="check" size={20} />
              </span>
              <div>
                <strong>{stats.delivered}</strong>
                <span>Delivered</span>
              </div>
            </div>
            <div className="stat-card">
              <span className="stat-icon tone-violet">
                <Icon name="trending" size={20} />
              </span>
              <div>
                <strong>{formatCurrency(stats.spent)}</strong>
                <span>Lifetime spend</span>
              </div>
            </div>
          </div>

          <div className="tabs">
            {FILTERS.map((option) => (
              <button
                key={option.key}
                className={`tab${filter === option.key ? ' active' : ''}`}
                onClick={() => setFilter(option.key)}
              >
                {option.label}
                <span className="tab-count">{counts[option.key]}</span>
              </button>
            ))}
          </div>

          {orders.length === 0 ? (
            <EmptyState
              icon="📦"
              title="No orders yet"
              message="Your confirmed orders will appear here with live status tracking."
              action={
                <button className="btn btn-primary" onClick={() => navigate('/catalog')}>
                  <Icon name="home" size={17} /> Start shopping
                </button>
              }
            />
          ) : filteredOrders.length === 0 ? (
            <EmptyState
              icon="🔎"
              title="Nothing here"
              message="No orders match this view. Try another filter or search term."
              action={
                <button
                  className="btn btn-soft"
                  onClick={() => {
                    setFilter('all');
                    setQuery('');
                  }}
                >
                  Reset view
                </button>
              }
            />
          ) : (
            <div className="orders-list">
              {filteredOrders.map((order) => (
                <article className="order-card" key={order.orderId}>
                  <div className="order-top">
                    <div className="order-id-block">
                      <span className="order-id">Order #{order.orderId}</span>
                      <span className="order-date">{formatDate(order.createdAt, true)}</span>
                    </div>
                    <div className="order-actions">
                      {order.paymentStatus && <StatusBadge status={order.paymentStatus} />}
                      <StatusBadge status={order.orderStatus} />
                    </div>
                  </div>

                  <div className="order-items">
                    {order.items?.map((item) => {
                      const medicine = categoryLookup.get(item.medicineId);
                      const meta = getCategoryMeta(medicine?.category);
                      return (
                        <div className="order-item" key={item.orderItemId}>
                          <span className={`order-item-thumb tone-${meta.tone}`} aria-hidden="true">
                            {meta.emoji}
                          </span>
                          <div className="order-item-info">
                            <strong>{item.medicineName}</strong>
                            <span>
                              {item.quantity} × {formatCurrency(item.unitPrice)}
                            </span>
                          </div>
                          <span className="order-item-sub">{formatCurrency(item.subtotal)}</span>
                        </div>
                      );
                    })}
                  </div>

                  {order.orderStatus === 'CANCELLED' ? (
                    <div className="cancelled-banner">
                      <Icon name="alert" size={16} />
                      This order was cancelled and the reserved stock was returned to inventory.
                    </div>
                  ) : (
                    renderTimeline(order)
                  )}

                  <div className="order-footer">
                    <div className="order-total">
                      <span>Total</span>
                      <strong>{formatCurrency(order.totalAmount)}</strong>
                    </div>
                    <div className="order-actions">
                      <button className="btn btn-ghost btn-sm" onClick={() => openOrderDetails(order)}>
                        <Icon name="eye" size={15} />
                        Details
                      </button>
                      {order.orderStatus !== 'CANCELLED' && order.paymentStatus !== 'SUCCESS' && (
                        <button
                          className="btn btn-primary btn-sm"
                          onClick={() => handlePayNow(order)}
                          disabled={payingOrderId === order.orderId}
                        >
                          {payingOrderId === order.orderId ? <InlineSpinner /> : <Icon name="shield" size={15} />}
                          Pay now
                        </button>
                      )}
                      {canCancel(order.orderStatus) && (
                        <button className="btn btn-soft btn-sm" onClick={() => setCancelTarget(order)}>
                          <Icon name="x" size={15} />
                          Cancel
                        </button>
                      )}
                      <button className="btn btn-primary btn-sm" onClick={() => handleReorder(order)}>
                        <Icon name="refresh" size={15} />
                        Reorder
                      </button>
                    </div>
                  </div>
                </article>
              ))}
            </div>
          )}
        </>
      )}

      <Modal
        open={Boolean(selected)}
        onClose={() => setSelected(null)}
        title={selected ? `Order #${selected.orderId}` : 'Order'}
        subtitle={selected ? `Placed ${formatDate(selected.createdAt, true)}` : ''}
        size="lg"
        footer={
          selected && (
            <div className="modal-actions">
              {canCancel(selected.orderStatus) && (
                <button
                  className="btn btn-soft"
                  onClick={() => {
                    setCancelTarget(selected);
                  }}
                >
                  <Icon name="x" size={16} /> Cancel order
                </button>
              )}
              <button className="btn btn-primary" onClick={() => handleReorder(selected)}>
                <Icon name="refresh" size={16} /> Reorder items
              </button>
            </div>
          )
        }
      >
        {selected && (
          <div className="order-detail">
            <div className="order-detail-head">
              <StatusBadge status={selected.orderStatus} />
              <span className="order-detail-total">{formatCurrency(selected.totalAmount)}</span>
            </div>

            {selected.orderStatus !== 'CANCELLED' && renderTimeline(selected)}

            <div className="detail-table">
              <div className="detail-table-head">
                <span>Item</span>
                <span>Qty</span>
                <span>Unit price</span>
                <span>Subtotal</span>
              </div>
              {selected.items?.map((item) => (
                <div className="detail-table-row" key={item.orderItemId}>
                  <span className="detail-table-name">{item.medicineName}</span>
                  <span>{item.quantity}</span>
                  <span>{formatCurrency(item.unitPrice)}</span>
                  <span>{formatCurrency(item.subtotal)}</span>
                </div>
              ))}
            </div>

            <div className="detail-meta-grid">
              <div>
                <span>Order ID</span>
                <strong>#{selected.orderId}</strong>
              </div>
              <div>
                <span>Placed on</span>
                <strong>{formatDate(selected.createdAt, true)}</strong>
              </div>
              <div>
                <span>Last update</span>
                <strong>{formatDate(selected.updatedAt, true)}</strong>
              </div>
              <div>
                <span>Items</span>
                <strong>{selected.items?.reduce((total, item) => total + item.quantity, 0)} units</strong>
              </div>
            </div>

            {detailLoading ? (
              <p className="modal-text small">Loading payment and delivery tracking…</p>
            ) : (
              <>
                {selectedPayment && (
                  <div className="detail-meta-grid" style={{ marginTop: '1rem' }}>
                    <div>
                      <span>Payment status</span>
                      <strong><StatusBadge status={selectedPayment.status} /></strong>
                    </div>
                    <div>
                      <span>Gateway</span>
                      <strong>{selectedPayment.gatewayName}</strong>
                    </div>
                    <div>
                      <span>Gateway Order ID</span>
                      <strong>{selectedPayment.gatewayOrderId || '—'}</strong>
                    </div>
                    <div>
                      <span>Payment ID</span>
                      <strong>{selectedPayment.gatewayPaymentId || '—'}</strong>
                    </div>
                    {selectedPayment.paidAt && (
                      <div>
                        <span>Paid at</span>
                        <strong>{formatDate(selectedPayment.paidAt, true)}</strong>
                      </div>
                    )}
                  </div>
                )}

                {selectedDelivery && (
                  <div style={{ marginTop: '1rem' }}>
                    <h4 style={{ marginBottom: '0.5rem' }}>Delivery Tracking</h4>
                    <div className="timeline">
                      {DELIVERY_FLOW.map((step) => {
                        const idx = DELIVERY_FLOW.indexOf(selectedDelivery.deliveryStatus);
                        const stepIdx = DELIVERY_FLOW.indexOf(step);
                        const state = idx >= 0 && stepIdx < idx ? 'done' : stepIdx === idx ? 'current' : '';
                        return (
                          <div className={`timeline-step ${state}`} key={step}>
                            <span className="timeline-dot">
                              {state === 'done' ? <Icon name="check" size={11} strokeWidth={3} /> : null}
                            </span>
                            <span className="timeline-label">{STATUS_META[step]?.label || step}</span>
                          </div>
                        );
                      })}
                    </div>
                    <div className="detail-meta-grid" style={{ marginTop: '0.75rem' }}>
                      <div>
                        <span>Tracking number</span>
                        <strong>{selectedDelivery.trackingNumber}</strong>
                      </div>
                      <div>
                        <span>Courier</span>
                        <strong>{selectedDelivery.courierPartner}</strong>
                      </div>
                      <div>
                        <span>Delivery status</span>
                        <strong><StatusBadge status={selectedDelivery.deliveryStatus} /></strong>
                      </div>
                      <div>
                        <span>Recipient</span>
                        <strong>
                          {selectedDelivery.recipientName}
                          {selectedDelivery.recipientPhone ? ` · ${selectedDelivery.recipientPhone}` : ''}
                        </strong>
                      </div>
                      <div>
                        <span>Address</span>
                        <strong>{selectedDelivery.deliveryAddress}</strong>
                      </div>
                      <div>
                        <span>Shipment created</span>
                        <strong>{formatDate(selectedDelivery.createdAt, true)}</strong>
                      </div>
                      {selectedDelivery.shippedAt && (
                        <div>
                          <span>Shipped at</span>
                          <strong>{formatDate(selectedDelivery.shippedAt, true)}</strong>
                        </div>
                      )}
                      <div>
                        <span>Estimated delivery</span>
                        <strong>{formatDate(selectedDelivery.estimatedDeliveryAt, false)}</strong>
                      </div>
                      {selectedDelivery.deliveredAt && (
                        <div>
                          <span>Delivered at</span>
                          <strong>{formatDate(selectedDelivery.deliveredAt, true)}</strong>
                        </div>
                      )}
                      {selectedDelivery.notes && (
                        <div>
                          <span>Notes</span>
                          <strong>{selectedDelivery.notes}</strong>
                        </div>
                      )}
                    </div>
                  </div>
                )}
              </>
            )}
          </div>
        )}
      </Modal>

      <Modal
        open={Boolean(cancelTarget)}
        onClose={() => setCancelTarget(null)}
        title="Cancel this order?"
        subtitle={cancelTarget ? `Order #${cancelTarget.orderId} · ${formatCurrency(cancelTarget.totalAmount)}` : ''}
        size="sm"
        footer={
          <div className="modal-actions">
            <button className="btn btn-ghost" onClick={() => setCancelTarget(null)}>
              Keep order
            </button>
            <button className="btn btn-danger" onClick={confirmCancel} disabled={cancelling}>
              {cancelling ? <InlineSpinner /> : <Icon name="x" size={16} />}
              {cancelling ? 'Cancelling…' : 'Yes, cancel'}
            </button>
          </div>
        }
      >
        <p className="modal-text">
          The reserved stock for these items will be returned to inventory immediately through the
          medicine service. This action cannot be undone.
        </p>
        <ul className="cancel-list">
          {cancelTarget?.items?.map((item) => (
            <li key={item.orderItemId}>
              <span>{item.medicineName}</span>
              <span>× {item.quantity}</span>
            </li>
          ))}
        </ul>
      </Modal>
    </div>
  );
}
