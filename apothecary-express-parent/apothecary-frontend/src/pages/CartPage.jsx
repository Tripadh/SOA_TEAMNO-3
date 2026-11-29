import { useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { api } from '../api';
import { useAuth } from '../context/AuthContext';
import { useCart } from '../context/CartContext';
import { useToast } from '../context/ToastContext';
import { formatCurrency, getCategoryMeta, getErrorMessage } from '../utils';
import EmptyState from '../components/EmptyState';
import Icon from '../components/Icons';
import QuantityStepper from '../components/QuantityStepper';
import { InlineSpinner } from '../components/Skeleton';

export default function CartPage() {
  const { items, removeItem, setQuantity, clearCart, subtotal, count } = useCart();
  const { isAuthenticated, user } = useAuth();
  const toast = useToast();
  const navigate = useNavigate();
  const [placing, setPlacing] = useState(false);
  const [clearing, setClearing] = useState(false);
  const [recipientName, setRecipientName] = useState(user?.name || '');
  const [recipientPhone, setRecipientPhone] = useState('');
  const [shippingAddress, setShippingAddress] = useState('');

  const openRazorpayCheckout = (orderData, paymentData) => {
    if (!window.Razorpay || !paymentData?.gatewayKeyId || !paymentData?.gatewayOrderId) {
      toast.info('Order created', 'Complete payment from your Orders page.');
      navigate('/orders');
      return;
    }

    const rzp = new window.Razorpay({
      key: paymentData.gatewayKeyId,
      amount: Math.round(Number(paymentData.amount) * 100),
      currency: paymentData.currency || 'INR',
      name: 'Apothecary Express',
      description: `Order #${orderData.orderId}`,
      order_id: paymentData.gatewayOrderId,
      prefill: {
        name: recipientName || user?.name || '',
        email: user?.email || '',
        contact: recipientPhone || '',
      },
      handler: async (response) => {
        try {
          await api.post('/payments/verify', {
            orderId: orderData.orderId,
            gatewayOrderId: response.razorpay_order_id,
            gatewayPaymentId: response.razorpay_payment_id,
            gatewaySignature: response.razorpay_signature,
          });
          toast.success('Payment verified', `Order #${orderData.orderId} is paid and ready for fulfillment.`);
          navigate(`/orders?confirmed=${orderData.orderId}`);
        } catch (verifyError) {
          toast.error('Payment verification failed', getErrorMessage(verifyError));
          navigate('/orders');
        }
      },
      modal: {
        ondismiss: () => {
          toast.info('Payment pending', 'You can complete payment anytime from My Orders.');
          navigate('/orders');
        },
      },
    });

    rzp.on('payment.failed', async (failure) => {
      try {
        await api.post(`/payments/${orderData.orderId}/fail`, {
          reason: failure?.error?.description || 'Payment failed in checkout',
        });
      } catch {
        // Ignore secondary failure logging errors
      }
      toast.error('Payment failed', failure?.error?.description || 'Reserved stock was released.');
      navigate('/orders');
    });

    rzp.open();
  };

  const placeOrder = async () => {
    if (items.length === 0 || placing) return;

    if (!isAuthenticated) {
      toast.info('Sign in required', 'Please sign in to place your order.');
      navigate('/login', { state: { from: '/cart' } });
      return;
    }

    setPlacing(true);
    try {
      const { data: orderData } = await api.post('/orders', {
        items: items.map((item) => ({ medicineId: item.medicineId, quantity: item.quantity })),
        recipientName: recipientName.trim() || user?.name || undefined,
        recipientPhone: recipientPhone.trim() || undefined,
        shippingAddress: shippingAddress.trim() || undefined,
      });
      clearCart();
      toast.success('Order placed', 'Stock reserved. Initiating payment…');

      try {
        const { data: paymentData } = await api.post('/payments/initiate', {
          orderId: orderData.orderId,
        });
        openRazorpayCheckout(orderData, paymentData);
      } catch (paymentError) {
        toast.info('Order saved (payment pending)', getErrorMessage(paymentError));
        navigate('/orders');
      }
    } catch (error) {
      toast.error('Could not place order', getErrorMessage(error));
    } finally {
      setPlacing(false);
    }
  };

  if (items.length === 0) {
    return (
      <div className="page">
        <div className="page-head">
          <div>
            <h1 className="page-title">Your cart</h1>
            <p className="page-sub">Review your items before checkout.</p>
          </div>
        </div>
        <EmptyState
          icon="🛒"
          title="Your cart is empty"
          message="Browse the catalog and add medicines to get started."
          action={
            <Link to="/catalog" className="btn btn-primary">
              <Icon name="home" size={17} />
              Browse catalog
            </Link>
          }
        />
      </div>
    );
  }

  return (
    <div className="page">
      <div className="page-head">
        <div>
          <h1 className="page-title">Your cart</h1>
          <p className="page-sub">
            {count} item{count === 1 ? '' : 's'} ready for checkout.
          </p>
        </div>
        <Link to="/catalog" className="btn btn-ghost btn-sm">
          <Icon name="arrow-right" size={16} />
          Continue shopping
        </Link>
      </div>

      <div className="cart-layout">
        <div className="cart-list">
          {items.map((item) => {
            const meta = getCategoryMeta(item.category);
            return (
              <div className="cart-row" key={item.medicineId}>
                <div className={`cart-thumb tone-${meta.tone}`} aria-hidden="true">
                  {meta.emoji}
                </div>

                <div className="cart-info">
                  <h3>{item.name}</h3>
                  <div className="cart-tags">
                    <span className="category-tag">{item.category}</span>
                    {item.prescriptionRequired && <span className="rx-badge">Rx</span>}
                    <span className="cart-unit">{formatCurrency(item.price)} each</span>
                  </div>
                </div>

                <div className="cart-controls">
                  <QuantityStepper
                    compact
                    value={item.quantity}
                    onChange={(value) => setQuantity(item.medicineId, value)}
                    min={1}
                    max={Math.max(1, item.stockQuantity)}
                  />
                  <span className="cart-line">{formatCurrency(item.price * item.quantity)}</span>
                  <button
                    className="icon-btn danger"
                    onClick={() => {
                      removeItem(item.medicineId);
                      toast.info('Removed item', `${item.name} was removed from your cart.`);
                    }}
                    aria-label={`Remove ${item.name}`}
                  >
                    <Icon name="trash" size={17} />
                  </button>
                </div>
              </div>
            );
          })}

          <div className="cart-list-foot">
            <button
              className="text-btn danger"
              onClick={() => {
                if (clearing) {
                  clearCart();
                  toast.info('Cart cleared', 'All items were removed from your cart.');
                }
                setClearing(!clearing);
              }}
            >
              <Icon name="trash" size={15} />
              {clearing ? 'Tap again to clear cart' : 'Clear cart'}
            </button>
          </div>
        </div>

        <aside className="summary-card">
          <h3>Order summary</h3>

          <div className="summary-row">
            <span>Items</span>
            <span>{count}</span>
          </div>
          <div className="summary-row">
            <span>Subtotal</span>
            <span>{formatCurrency(subtotal)}</span>
          </div>
          <div className="summary-row">
            <span>Delivery</span>
            <span className="free">Free</span>
          </div>

          <div className="summary-divider" />

          <div className="summary-row total">
            <span>Total</span>
            <span>{formatCurrency(subtotal)}</span>
          </div>

          {isAuthenticated && (
            <div className="form-grid" style={{ marginBottom: '1rem' }}>
              <label className="field span-2">
                <span>Recipient name</span>
                <input
                  value={recipientName}
                  onChange={(e) => setRecipientName(e.target.value)}
                  placeholder="Full name for delivery"
                />
              </label>
              <label className="field span-2">
                <span>Phone</span>
                <input
                  value={recipientPhone}
                  onChange={(e) => setRecipientPhone(e.target.value)}
                  placeholder="Contact number"
                />
              </label>
              <label className="field span-2">
                <span>Delivery address</span>
                <input
                  value={shippingAddress}
                  onChange={(e) => setShippingAddress(e.target.value)}
                  placeholder="Street, city, PIN code"
                />
              </label>
            </div>
          )}

          <button className="btn btn-primary btn-block" onClick={placeOrder} disabled={placing}>
            {placing ? (
              <>
                <InlineSpinner />
                Placing order…
              </>
            ) : isAuthenticated ? (
              <>
                <Icon name="shield" size={17} />
                Place order
              </>
            ) : (
              <>
                <Icon name="lock" size={17} />
                Sign in to checkout
              </>
            )}
          </button>

          <ul className="trust-list">
            <li>
              <Icon name="check" size={15} /> Stock is reserved atomically at checkout
            </li>
            <li>
              <Icon name="check" size={15} /> JWT-secured gateway on every request
            </li>
            <li>
              <Icon name="check" size={15} /> Cancel anytime before shipping
            </li>
          </ul>

          {!isAuthenticated && (
            <p className="summary-note">
              New here? <Link to="/register">Create an account</Link> in seconds.
            </p>
          )}
        </aside>
      </div>
    </div>
  );
}
