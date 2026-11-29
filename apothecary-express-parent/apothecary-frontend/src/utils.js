export const ORDER_FLOW = [
  'PAYMENT_PENDING',
  'PAID',
  'PROCESSING',
  'PACKED',
  'SHIPPED',
  'OUT_FOR_DELIVERY',
  'DELIVERED',
];

export const DELIVERY_FLOW = ['PROCESSING', 'PACKED', 'SHIPPED', 'OUT_FOR_DELIVERY', 'DELIVERED'];

export const DELIVERY_TRANSITIONS = {
  PROCESSING: ['PACKED', 'CANCELLED', 'DELIVERY_FAILED'],
  PACKED: ['SHIPPED', 'CANCELLED', 'DELIVERY_FAILED'],
  SHIPPED: ['OUT_FOR_DELIVERY', 'DELIVERY_FAILED', 'RETURNED'],
  OUT_FOR_DELIVERY: ['DELIVERED', 'DELIVERY_FAILED', 'RETURNED'],
  DELIVERY_FAILED: ['PROCESSING', 'OUT_FOR_DELIVERY', 'RETURNED', 'CANCELLED'],
  DELIVERED: ['RETURNED'],
  CANCELLED: [],
  RETURNED: [],
};

export const STATUS_META = {
  PENDING: { label: 'Pending', tone: 'pending' },
  PAYMENT_PENDING: { label: 'Awaiting payment', tone: 'pending' },
  PAID: { label: 'Paid', tone: 'confirmed' },
  CONFIRMED: { label: 'Confirmed', tone: 'confirmed' },
  PROCESSING: { label: 'Processing', tone: 'processing' },
  PACKED: { label: 'Packed', tone: 'processing' },
  SHIPPED: { label: 'Shipped', tone: 'shipped' },
  OUT_FOR_DELIVERY: { label: 'Out for delivery', tone: 'shipped' },
  DELIVERED: { label: 'Delivered', tone: 'delivered' },
  CANCELLED: { label: 'Cancelled', tone: 'cancelled' },
  CREATED: { label: 'Created', tone: 'pending' },
  SUCCESS: { label: 'Paid', tone: 'delivered' },
  FAILED: { label: 'Payment failed', tone: 'cancelled' },
  DELIVERY_FAILED: { label: 'Delivery failed', tone: 'cancelled' },
  RETURNED: { label: 'Returned', tone: 'cancelled' },
};

export const CATEGORY_META = {
  'Pain Relief': { emoji: '💊', tone: 'mint' },
  Antibiotics: { emoji: '🦠', tone: 'blue' },
  Allergy: { emoji: '🌾', tone: 'amber' },
  Digestion: { emoji: '🥣', tone: 'orange' },
  Supplements: { emoji: '💪', tone: 'lime' },
  'Heart Health': { emoji: '❤️', tone: 'rose' },
  Cholesterol: { emoji: '🧪', tone: 'violet' },
  Diabetes: { emoji: '🩸', tone: 'coral' },
};

const FALLBACK_CATEGORY = { emoji: '💊', tone: 'mint' };

export function getCategoryMeta(category) {
  return CATEGORY_META[category] || FALLBACK_CATEGORY;
}

export function formatCurrency(value) {
  const amount = Number(value ?? 0);
  return `₹${amount.toLocaleString('en-IN', {
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  })}`;
}

export function formatDate(value, withTime = false) {
  if (!value) return '—';
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return '—';
  return date.toLocaleString('en-IN', {
    day: 'numeric',
    month: 'short',
    year: 'numeric',
    ...(withTime ? { hour: '2-digit', minute: '2-digit' } : {}),
  });
}

export function getInitials(name) {
  if (!name) return '?';
  return name
    .trim()
    .split(/\s+/)
    .slice(0, 2)
    .map((part) => part[0]?.toUpperCase() ?? '')
    .join('');
}

export function stockLevel(stockQuantity) {
  const stock = Number(stockQuantity) || 0;
  if (stock === 0) return { label: 'Out of stock', className: 'danger', percent: 0 };
  if (stock <= 20) return { label: `Only ${stock} left`, className: 'warning', percent: Math.max(12, stock * 4) };
  return { label: `${stock} in stock`, className: 'ok', percent: Math.min(100, 30 + stock / 4) };
}

export function getErrorMessage(error, fallback = 'Something went wrong. Please try again.') {
  const data = error?.response?.data;
  if (!data) {
    if (error?.code === 'ERR_NETWORK') return 'Cannot reach the API gateway. Make sure the backend services are running.';
    return error?.message || fallback;
  }
  if (typeof data === 'string') return data;
  if (data.details && typeof data.details === 'object') {
    const first = Object.values(data.details)[0];
    if (first) return first;
  }
  return data.message || fallback;
}

export function canCancel(orderStatus) {
  return ['PENDING', 'PAYMENT_PENDING', 'PAID', 'CONFIRMED', 'PROCESSING', 'PACKED'].includes(orderStatus);
}
