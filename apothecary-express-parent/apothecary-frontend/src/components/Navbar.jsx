import { useEffect, useRef, useState } from 'react';
import { Link, NavLink, useLocation, useNavigate } from 'react-router-dom';
import { useAuth } from '../context/AuthContext';
import { useCart } from '../context/CartContext';
import { useToast } from '../context/ToastContext';
import { getInitials } from '../utils';
import Icon from './Icons';

export default function Navbar({ theme, onToggleTheme }) {
  const { user, isAuthenticated, isAdmin, logout } = useAuth();
  const { count } = useCart();
  const toast = useToast();
  const navigate = useNavigate();
  const location = useLocation();
  const [menuOpen, setMenuOpen] = useState(false);
  const [mobileOpen, setMobileOpen] = useState(false);
  const menuRef = useRef(null);

  useEffect(() => {
    setMenuOpen(false);
    setMobileOpen(false);
  }, [location.pathname]);

  useEffect(() => {
    if (!menuOpen) return undefined;
    const handleClick = (event) => {
      if (menuRef.current && !menuRef.current.contains(event.target)) {
        setMenuOpen(false);
      }
    };
    document.addEventListener('mousedown', handleClick);
    return () => document.removeEventListener('mousedown', handleClick);
  }, [menuOpen]);

  const handleLogout = () => {
    logout();
    setMenuOpen(false);
    setMobileOpen(false);
    toast.info('Signed out', 'You have been securely logged out.');
    navigate('/catalog');
  };

  const navClass = ({ isActive }) => `nav-link${isActive ? ' active' : ''}`;

  return (
    <header className="navbar">
      <div className="nav-inner">
        <Link to="/catalog" className="brand" aria-label="Apothecary Express home">
          <span className="brand-mark">
            <Icon name="cross" size={18} />
          </span>
          <span className="brand-text">
            <span className="brand-name">Apothecary</span>
            <span className="brand-sub">Express</span>
          </span>
        </Link>

        <nav className="nav-links" aria-label="Primary">
          <NavLink to="/catalog" className={navClass}>
            <Icon name="home" size={17} />
            Catalog
          </NavLink>
          {isAuthenticated && (
            <NavLink to="/orders" className={navClass}>
              <Icon name="package" size={17} />
              Orders
            </NavLink>
          )}
          {isAdmin && (
            <NavLink to="/admin" className={navClass}>
              <Icon name="shield" size={17} />
              Admin
            </NavLink>
          )}
        </nav>

        <div className="nav-actions">
          <button
            className="icon-btn"
            onClick={onToggleTheme}
            aria-label={`Switch to ${theme === 'dark' ? 'light' : 'dark'} mode`}
            title={`Switch to ${theme === 'dark' ? 'light' : 'dark'} mode`}
          >
            <Icon name={theme === 'dark' ? 'sun' : 'moon'} size={19} />
          </button>

          <Link to="/cart" className="cart-pill" aria-label={`Cart, ${count} items`}>
            <Icon name="cart" size={18} />
            <span className="cart-label">Cart</span>
            {count > 0 && (
              <span className="cart-count" key={count}>
                {count}
              </span>
            )}
          </Link>

          {isAuthenticated ? (
            <div className="user-menu" ref={menuRef}>
              <button
                className="user-chip"
                onClick={() => setMenuOpen((open) => !open)}
                aria-expanded={menuOpen}
                aria-haspopup="menu"
              >
                <span className="avatar">{getInitials(user?.name)}</span>
                <span className="user-chip-name">{user?.name?.split(' ')[0] || 'Account'}</span>
                <Icon name="chevron-down" size={15} />
              </button>

              {menuOpen && (
                <div className="user-dropdown" role="menu">
                  <div className="dropdown-head">
                    <strong>{user?.name}</strong>
                    <span>{user?.email}</span>
                    {isAdmin && <span className="badge badge-admin">ADMIN</span>}
                  </div>
                  <Link to="/profile" className="dropdown-item" role="menuitem">
                    <Icon name="user" size={16} />
                    Profile
                  </Link>
                  <Link to="/orders" className="dropdown-item" role="menuitem">
                    <Icon name="package" size={16} />
                    My orders
                  </Link>
                  {isAdmin && (
                    <Link to="/admin" className="dropdown-item" role="menuitem">
                      <Icon name="shield" size={16} />
                      Admin console
                    </Link>
                  )}
                  <button className="dropdown-item danger" onClick={handleLogout} role="menuitem">
                    <Icon name="logout" size={16} />
                    Sign out
                  </button>
                </div>
              )}
            </div>
          ) : (
            <Link to="/login" className="btn btn-primary btn-sm nav-signin">
              Sign in
            </Link>
          )}

          <button
            className="icon-btn mobile-toggle"
            onClick={() => setMobileOpen((open) => !open)}
            aria-label="Toggle menu"
            aria-expanded={mobileOpen}
          >
            <Icon name={mobileOpen ? 'x' : 'menu'} size={22} />
          </button>
        </div>
      </div>

      {mobileOpen && (
        <div className="mobile-menu">
          <NavLink to="/catalog" className={navClass}>
            <Icon name="home" size={18} />
            Catalog
          </NavLink>
          {isAuthenticated && (
            <NavLink to="/orders" className={navClass}>
              <Icon name="package" size={18} />
              My orders
            </NavLink>
          )}
          {isAdmin && (
            <NavLink to="/admin" className={navClass}>
              <Icon name="shield" size={18} />
              Admin console
            </NavLink>
          )}
          <NavLink to="/cart" className={navClass}>
            <Icon name="cart" size={18} />
            Cart {count > 0 ? `(${count})` : ''}
          </NavLink>
          {isAuthenticated ? (
            <>
              <NavLink to="/profile" className={navClass}>
                <Icon name="user" size={18} />
                Profile
              </NavLink>
              <button className="mobile-link danger" onClick={handleLogout}>
                <Icon name="logout" size={18} />
                Sign out
              </button>
            </>
          ) : (
            <Link to="/login" className="btn btn-primary btn-block">
              Sign in
            </Link>
          )}
        </div>
      )}
    </header>
  );
}
