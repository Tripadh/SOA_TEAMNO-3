import { useEffect, useMemo, useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { api } from '../api';
import { useAuth } from '../context/AuthContext';
import { useTheme } from '../context/ThemeContext';
import { useToast } from '../context/ToastContext';
import { formatCurrency, getInitials } from '../utils';
import Icon from '../components/Icons';

const ACTIVE_STATUSES = ['PENDING', 'CONFIRMED', 'PROCESSING', 'SHIPPED'];

export default function ProfilePage() {
  const { user, isAdmin, logout } = useAuth();
  const { theme, toggle } = useTheme();
  const toast = useToast();
  const navigate = useNavigate();
  const [orders, setOrders] = useState([]);

  useEffect(() => {
    let active = true;
    api
      .get('/orders/my')
      .then(({ data }) => {
        if (active && Array.isArray(data)) setOrders(data);
      })
      .catch(() => {
        // Orders are supplementary here; ignore failures.
      });
    return () => {
      active = false;
    };
  }, []);

  const stats = useMemo(() => {
    const activeOrders = orders.filter((order) => ACTIVE_STATUSES.includes(order.orderStatus)).length;
    const spent = orders
      .filter((order) => order.orderStatus !== 'CANCELLED')
      .reduce((total, order) => total + Number(order.totalAmount || 0), 0);
    return { total: orders.length, active: activeOrders, spent };
  }, [orders]);

  const handleLogout = () => {
    logout();
    toast.info('Signed out', 'You have been securely logged out.');
    navigate('/catalog');
  };

  return (
    <div className="page">
      <div className="page-head">
        <div>
          <h1 className="page-title">Profile</h1>
          <p className="page-sub">Manage your account and preferences.</p>
        </div>
      </div>

      <section className="profile-hero">
        <div className="profile-avatar">{getInitials(user?.name)}</div>
        <div className="profile-identity">
          <h2>{user?.name || 'Account'}</h2>
          <p>{user?.email}</p>
          <div className="profile-badges">
            <span className={`badge ${isAdmin ? 'badge-admin' : 'badge-user'}`}>
              {isAdmin ? 'Administrator' : 'Customer'}
            </span>
            <span className="badge">
              <Icon name="lock" size={12} /> JWT session
            </span>
          </div>
        </div>
        <Link to="/orders" className="btn btn-soft btn-sm">
          <Icon name="package" size={16} />
          View orders
        </Link>
      </section>

      <div className="stat-grid compact">
        <div className="stat-card">
          <span className="stat-icon tone-mint">
            <Icon name="package" size={20} />
          </span>
          <div>
            <strong>{stats.total}</strong>
            <span>Orders placed</span>
          </div>
        </div>
        <div className="stat-card">
          <span className="stat-icon tone-blue">
            <Icon name="truck" size={20} />
          </span>
          <div>
            <strong>{stats.active}</strong>
            <span>In progress</span>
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

      <div className="profile-grid">
        <section className="panel">
          <div className="panel-head">
            <h3>Account details</h3>
            <Icon name="user" size={18} />
          </div>
          <dl className="kv-list">
            <div className="kv-row">
              <dt>Full name</dt>
              <dd>{user?.name || '—'}</dd>
            </div>
            <div className="kv-row">
              <dt>Email address</dt>
              <dd>{user?.email || '—'}</dd>
            </div>
            <div className="kv-row">
              <dt>User ID</dt>
              <dd>#{user?.id ?? '—'}</dd>
            </div>
            <div className="kv-row">
              <dt>Role</dt>
              <dd>{user?.role || '—'}</dd>
            </div>
            <div className="kv-row">
              <dt>Authentication</dt>
              <dd>JWT · 24 hour expiry</dd>
            </div>
          </dl>
        </section>

        <section className="panel">
          <div className="panel-head">
            <h3>Preferences</h3>
            <Icon name="sliders" size={18} />
          </div>

          <div className="pref-row">
            <div>
              <strong>Appearance</strong>
              <span>{theme === 'dark' ? 'Dark' : 'Light'} mode enabled</span>
            </div>
            <button className="btn btn-ghost btn-sm" onClick={toggle}>
              <Icon name={theme === 'dark' ? 'sun' : 'moon'} size={16} />
              Switch
            </button>
          </div>

          <div className="pref-row">
            <div>
              <strong>Cart</strong>
              <span>Items are saved on this device</span>
            </div>
            <Link to="/cart" className="btn btn-ghost btn-sm">
              Open cart
            </Link>
          </div>

          <div className="pref-row">
            <div>
              <strong>Session</strong>
              <span>Signed in securely</span>
            </div>
            <button className="btn btn-ghost btn-sm danger" onClick={handleLogout}>
              <Icon name="logout" size={16} />
              Sign out
            </button>
          </div>
        </section>

        {isAdmin && (
          <section className="panel panel-accent">
            <div className="panel-head">
              <h3>Admin console</h3>
              <Icon name="shield" size={18} />
            </div>
            <p className="panel-text">
              Manage inventory, adjust stock levels, and move orders through fulfilment.
            </p>
            <Link to="/admin" className="btn btn-primary btn-sm">
              Open admin console
              <Icon name="arrow-right" size={16} />
            </Link>
          </section>
        )}
      </div>
    </div>
  );
}
