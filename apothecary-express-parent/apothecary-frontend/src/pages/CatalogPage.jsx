import { useEffect, useMemo, useState } from 'react';
import { api } from '../api';
import { useAuth } from '../context/AuthContext';
import { useCart } from '../context/CartContext';
import { useToast } from '../context/ToastContext';
import { formatCurrency, getCategoryMeta, getErrorMessage, stockLevel } from '../utils';
import EmptyState from '../components/EmptyState';
import Icon from '../components/Icons';
import MedicineCard from '../components/MedicineCard';
import Modal from '../components/Modal';
import QuantityStepper from '../components/QuantityStepper';
import { CatalogSkeleton } from '../components/Skeleton';

const SORT_OPTIONS = [
  { value: 'featured', label: 'Featured' },
  { value: 'price-asc', label: 'Price: low to high' },
  { value: 'price-desc', label: 'Price: high to low' },
  { value: 'name-asc', label: 'Name: A to Z' },
  { value: 'stock-desc', label: 'Stock: high to low' },
];

function describeMedicine(medicine) {
  if (medicine.prescriptionRequired) {
    return `A prescription-only product in the ${medicine.category} category. Upload or present a valid prescription and confirm dosage with a licensed physician before use.`;
  }
  return `An over-the-counter product in the ${medicine.category} category. Follow the label directions and consult a pharmacist if symptoms persist.`;
}

export default function CatalogPage() {
  const { isAuthenticated } = useAuth();
  const cart = useCart();
  const toast = useToast();

  const [medicines, setMedicines] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [query, setQuery] = useState('');
  const [category, setCategory] = useState('All');
  const [sort, setSort] = useState('featured');
  const [rxOnly, setRxOnly] = useState(false);
  const [inStockOnly, setInStockOnly] = useState(false);
  const [selected, setSelected] = useState(null);
  const [detailQty, setDetailQty] = useState(1);

  const loadMedicines = async () => {
    setLoading(true);
    setError('');
    try {
      const { data } = await api.get('/medicines');
      setMedicines(Array.isArray(data) ? data : []);
    } catch (requestError) {
      setError(getErrorMessage(requestError, 'Could not load the medicine catalog.'));
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    loadMedicines();
  }, []);

  const categories = useMemo(() => {
    const counts = new Map();
    medicines.forEach((medicine) => {
      counts.set(medicine.category, (counts.get(medicine.category) || 0) + 1);
    });
    return Array.from(counts.entries())
      .sort((a, b) => a[0].localeCompare(b[0]))
      .map(([name, count]) => ({ name, count }));
  }, [medicines]);

  const filtered = useMemo(() => {
    const needle = query.trim().toLowerCase();

    const list = medicines.filter((medicine) => {
      if (category !== 'All' && medicine.category !== category) return false;
      if (rxOnly && !medicine.prescriptionRequired) return false;
      if (inStockOnly && medicine.stockQuantity <= 0) return false;
      if (needle) {
        const haystack = `${medicine.name} ${medicine.category}`.toLowerCase();
        if (!haystack.includes(needle)) return false;
      }
      return true;
    });

    switch (sort) {
      case 'price-asc':
        return [...list].sort((a, b) => Number(a.price) - Number(b.price));
      case 'price-desc':
        return [...list].sort((a, b) => Number(b.price) - Number(a.price));
      case 'name-asc':
        return [...list].sort((a, b) => a.name.localeCompare(b.name));
      case 'stock-desc':
        return [...list].sort((a, b) => b.stockQuantity - a.stockQuantity);
      default:
        return list;
    }
  }, [medicines, query, category, sort, rxOnly, inStockOnly]);

  const stats = useMemo(() => {
    const inStock = medicines.filter((medicine) => medicine.stockQuantity > 0).length;
    const minPrice = medicines.length
      ? Math.min(...medicines.map((medicine) => Number(medicine.price)))
      : 0;
    return { inStock, minPrice };
  }, [medicines]);

  const filtersActive = Boolean(query || category !== 'All' || rxOnly || inStockOnly);

  const clearFilters = () => {
    setQuery('');
    setCategory('All');
    setSort('featured');
    setRxOnly(false);
    setInStockOnly(false);
  };

  const openDetail = (medicine) => {
    setSelected(medicine);
    setDetailQty(1);
  };

  const handleAdd = (medicine, quantity = 1) => {
    if (medicine.stockQuantity <= 0) {
      toast.error('Out of stock', `${medicine.name} is currently unavailable.`);
      return;
    }
    cart.addItem(medicine, quantity);
    toast.success('Added to cart', `${medicine.name} × ${quantity}`);
  };

  const selectedMeta = selected ? getCategoryMeta(selected.category) : null;
  const selectedStock = selected ? stockLevel(selected.stockQuantity) : null;

  return (
    <div className="page">
      <section className="hero fade-in">
        <div className="hero-copy">
          <span className="eyebrow">
            <span className="pulse-dot" />
            Real-time microservices pharmacy
          </span>
          <h1 className="hero-title">
            Your health, <span className="grad-text">delivered</span> with care.
          </h1>
          <p className="hero-text">
            Browse the catalog, reserve stock atomically, and follow every order across our
            service-oriented Spring Boot platform.
          </p>

          <div className="hero-search">
            <Icon name="search" size={20} className="search-icon" />
            <input
              type="search"
              value={query}
              onChange={(event) => setQuery(event.target.value)}
              placeholder="Search medicines or categories…"
              aria-label="Search medicines"
            />
            {query && (
              <button className="search-clear" onClick={() => setQuery('')} aria-label="Clear search">
                <Icon name="x" size={16} />
              </button>
            )}
          </div>

          <div className="hero-stats">
            <div className="hero-stat">
              <strong>{medicines.length}</strong>
              <span>Products listed</span>
            </div>
            <div className="hero-stat">
              <strong>{categories.length}</strong>
              <span>Categories</span>
            </div>
            <div className="hero-stat">
              <strong>{stats.inStock}</strong>
              <span>Ready to ship</span>
            </div>
            <div className="hero-stat">
              <strong>{stats.minPrice ? formatCurrency(stats.minPrice) : '—'}</strong>
              <span>Starting price</span>
            </div>
          </div>
        </div>

        <div className="hero-art" aria-hidden="true">
          <span className="hero-orb one" />
          <span className="hero-orb two" />

          <div className="float-card float-a">
            <div className="float-head">
              <span className="mini-icon">
                <Icon name="package" size={16} />
              </span>
              <span>Order #1024</span>
              <span className="mini-status">Shipped</span>
            </div>
            <div className="mini-timeline">
              <span className="mini-dot done" />
              <span className="mini-line done" />
              <span className="mini-dot done" />
              <span className="mini-line done" />
              <span className="mini-dot active" />
              <span className="mini-line" />
              <span className="mini-dot" />
            </div>
            <p className="mini-note">
              <Icon name="check" size={13} /> Stock reserved atomically
            </p>
          </div>

          <div className="float-card float-b">
            <span className="float-emoji">💊</span>
            <div>
              <strong>Paracetamol 500mg</strong>
              <span>₹25.50 · In stock</span>
            </div>
          </div>

          <div className="float-card float-c">
            <span className="mini-icon">
              <Icon name="shield" size={16} />
            </span>
            <div>
              <strong>JWT secured</strong>
              <span>Gateway + Eureka</span>
            </div>
          </div>
        </div>
      </section>

      <section className="toolbar">
        <div className="toolbar-top">
          <div>
            <h2 className="section-title">Browse medicines</h2>
            <p className="section-sub">
              {loading ? 'Fetching catalog…' : `${filtered.length} of ${medicines.length} products`}
            </p>
          </div>
          <div className="toolbar-actions">
            <label className="select-wrap">
              <Icon name="sliders" size={16} />
              <select className="select" value={sort} onChange={(event) => setSort(event.target.value)}>
                {SORT_OPTIONS.map((option) => (
                  <option key={option.value} value={option.value}>
                    {option.label}
                  </option>
                ))}
              </select>
            </label>
            <button className="icon-btn" onClick={loadMedicines} title="Refresh catalog" aria-label="Refresh catalog">
              <Icon name="refresh" size={18} />
            </button>
          </div>
        </div>

        <div className="filter-row">
          <button
            className={`chip${category === 'All' ? ' active' : ''}`}
            onClick={() => setCategory('All')}
          >
            All <span className="chip-count">{medicines.length}</span>
          </button>
          {categories.map(({ name, count }) => (
            <button
              key={name}
              className={`chip${category === name ? ' active' : ''}`}
              onClick={() => setCategory(name)}
            >
              {name} <span className="chip-count">{count}</span>
            </button>
          ))}
        </div>

        <div className="filter-row secondary">
          <button
            className={`toggle-chip${rxOnly ? ' active' : ''}`}
            onClick={() => setRxOnly((value) => !value)}
            aria-pressed={rxOnly}
          >
            <Icon name="shield" size={15} />
            Prescription only
          </button>
          <button
            className={`toggle-chip${inStockOnly ? ' active' : ''}`}
            onClick={() => setInStockOnly((value) => !value)}
            aria-pressed={inStockOnly}
          >
            <Icon name="check" size={15} />
            In stock only
          </button>
          {filtersActive && (
            <button className="text-btn" onClick={clearFilters}>
              Clear filters
            </button>
          )}
        </div>
      </section>

      {error ? (
        <EmptyState
          icon="⚠️"
          title="Catalog unavailable"
          message={error}
          action={
            <button className="btn btn-primary" onClick={loadMedicines}>
              <Icon name="refresh" size={17} /> Try again
            </button>
          }
        />
      ) : loading ? (
        <CatalogSkeleton />
      ) : filtered.length === 0 ? (
        <EmptyState
          icon="🔎"
          title="No medicines match your filters"
          message="Try a different search term or clear the active filters."
          action={
            <button className="btn btn-soft" onClick={clearFilters}>
              Clear filters
            </button>
          }
        />
      ) : (
        <div className="catalog-grid">
          {filtered.map((medicine) => (
            <MedicineCard
              key={medicine.medicineId}
              medicine={medicine}
              onOpen={() => openDetail(medicine)}
              onAdd={() => handleAdd(medicine, 1)}
            />
          ))}
        </div>
      )}

      <Modal
        open={Boolean(selected)}
        onClose={() => setSelected(null)}
        title={selected?.name || 'Medicine'}
        subtitle={selected ? `${selected.category} · ${selected.prescriptionRequired ? 'Prescription required' : 'Over the counter'}` : ''}
        size="lg"
        footer={
          selected && (
            <div className="modal-cart-bar">
              <div>
                <span className="modal-total-label">Total</span>
                <strong className="modal-total">{formatCurrency(Number(selected.price) * detailQty)}</strong>
              </div>
              <button
                className="btn btn-primary"
                disabled={selected.stockQuantity <= 0}
                onClick={() => {
                  handleAdd(selected, detailQty);
                  setSelected(null);
                }}
              >
                <Icon name="cart" size={17} />
                {selected.stockQuantity > 0 ? 'Add to cart' : 'Out of stock'}
              </button>
            </div>
          )
        }
      >
        {selected && (
          <div className="detail-grid-layout">
            <div className={`detail-visual tone-${selectedMeta.tone}`}>
              <span>{selectedMeta.emoji}</span>
              {selected.prescriptionRequired && <span className="rx-badge">Rx</span>}
            </div>
            <div className="detail-info">
              <div className="detail-tags">
                <span className="category-tag">{selected.category}</span>
                <span className={`stock-label ${selectedStock.className}`}>{selectedStock.label}</span>
              </div>
              <p className="detail-desc">{describeMedicine(selected)}</p>

              <div className="detail-grid">
                <div className="detail-cell">
                  <span>Unit price</span>
                  <strong>{formatCurrency(selected.price)}</strong>
                </div>
                <div className="detail-cell">
                  <span>Stock left</span>
                  <strong>{selected.stockQuantity} units</strong>
                </div>
                <div className="detail-cell">
                  <span>Prescription</span>
                  <strong>{selected.prescriptionRequired ? 'Required' : 'Not required'}</strong>
                </div>
              </div>

              <div className={`stock-bar large${selectedStock.className === 'danger' ? ' is-danger' : ''}`}>
                <span className={`stock-fill ${selectedStock.className}`} style={{ width: `${selectedStock.percent}%` }} />
              </div>

              <div className="detail-qty">
                <div>
                  <span className="detail-qty-label">Quantity</span>
                  <p className="detail-qty-note">Reduced from live inventory when you order.</p>
                </div>
                <QuantityStepper
                  value={detailQty}
                  onChange={setDetailQty}
                  min={1}
                  max={Math.max(1, selected.stockQuantity)}
                />
              </div>

              {!isAuthenticated && (
                <p className="detail-hint">
                  <Icon name="info" size={15} />
                  You can add items now and sign in securely at checkout.
                </p>
              )}
            </div>
          </div>
        )}
      </Modal>
    </div>
  );
}
