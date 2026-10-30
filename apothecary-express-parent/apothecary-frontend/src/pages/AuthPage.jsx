import { useEffect, useState } from 'react';
import { Link, Navigate, useLocation, useNavigate } from 'react-router-dom';
import { useAuth } from '../context/AuthContext';
import { useTheme } from '../context/ThemeContext';
import { useToast } from '../context/ToastContext';
import { getErrorMessage } from '../utils';
import Icon from '../components/Icons';
import { InlineSpinner } from '../components/Skeleton';

const DEMO_ADMIN = { email: 'admin@apothecary.com', password: 'Admin@12345' };

export default function AuthPage() {
  const { login, register, isAuthenticated, loading } = useAuth();
  const { theme, toggle } = useTheme();
  const toast = useToast();
  const navigate = useNavigate();
  const location = useLocation();

  const isRegister = location.pathname === '/register';
  const redirectTo = location.state?.from || '/catalog';

  const [name, setName] = useState('');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [showPassword, setShowPassword] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState('');

  useEffect(() => {
    setError('');
  }, [isRegister]);

  if (!loading && isAuthenticated) {
    return <Navigate to={redirectTo} replace />;
  }

  const handleSubmit = async (event) => {
    event.preventDefault();
    setError('');
    setSubmitting(true);

    try {
      if (isRegister) {
        await register(name.trim(), email.trim(), password);
        toast.success('Account created', 'Welcome to Apothecary Express.');
      } else {
        await login(email.trim(), password);
        toast.success('Welcome back', 'You are signed in securely.');
      }
      navigate(redirectTo, { replace: true });
    } catch (requestError) {
      setError(
        getErrorMessage(
          requestError,
          isRegister
            ? 'Registration failed. That email may already be in use.'
            : 'Sign in failed. Please check your credentials.',
        ),
      );
    } finally {
      setSubmitting(false);
    }
  };

  const fillDemo = () => {
    setEmail(DEMO_ADMIN.email);
    setPassword(DEMO_ADMIN.password);
    setError('');
  };

  return (
    <div className="auth-page">
      <section className="auth-visual">
        <div className="auth-visual-inner">
          <Link to="/catalog" className="brand light">
            <span className="brand-mark">
              <Icon name="cross" size={18} />
            </span>
            <span className="brand-text">
              <span className="brand-name">Apothecary</span>
              <span className="brand-sub">Express</span>
            </span>
          </Link>

          <div className="auth-visual-copy">
            <h2>Healthcare, engineered as services.</h2>
            <p>
              A secure e-pharmaceutical supply chain built on independent Spring Boot
              microservices, coordinated through Eureka and an API gateway.
            </p>
          </div>

          <ul className="auth-features">
            <li>
              <span className="auth-feature-icon">
                <Icon name="package" size={19} />
              </span>
              <div>
                <strong>Atomic stock reservation</strong>
                <p>Concurrency-safe ordering that never oversells.</p>
              </div>
            </li>
            <li>
              <span className="auth-feature-icon">
                <Icon name="shield" size={19} />
              </span>
              <div>
                <strong>JWT-secured gateway</strong>
                <p>Every protected route is verified before routing.</p>
              </div>
            </li>
            <li>
              <span className="auth-feature-icon">
                <Icon name="truck" size={19} />
              </span>
              <div>
                <strong>Live order tracking</strong>
                <p>Follow orders from confirmed to delivered.</p>
              </div>
            </li>
          </ul>

          <div className="tech-badges">
            <span className="tech-badge">Spring Boot</span>
            <span className="tech-badge">Eureka</span>
            <span className="tech-badge">OpenFeign</span>
            <span className="tech-badge">JWT</span>
            <span className="tech-badge">React</span>
          </div>
        </div>
      </section>

      <section className="auth-panel">
        <button
          className="icon-btn auth-theme"
          onClick={toggle}
          aria-label={`Switch to ${theme === 'dark' ? 'light' : 'dark'} mode`}
        >
          <Icon name={theme === 'dark' ? 'sun' : 'moon'} size={19} />
        </button>

        <div className="auth-card">
          <div className="auth-card-head">
            <span className="brand-mark large">
              <Icon name="cross" size={22} />
            </span>
            <h1>{isRegister ? 'Create your account' : 'Welcome back'}</h1>
            <p>
              {isRegister
                ? 'Join Apothecary Express to order medicines and track deliveries.'
                : 'Sign in to browse medicines, place orders, and track fulfilment.'}
            </p>
          </div>

          {error && (
            <div className="auth-error" role="alert">
              <Icon name="alert" size={17} />
              <span>{error}</span>
            </div>
          )}

          <form className="auth-form" onSubmit={handleSubmit}>
            {isRegister && (
              <label className="field">
                <span>Full name</span>
                <div className="input-wrap">
                  <Icon name="user" size={17} />
                  <input
                    type="text"
                    value={name}
                    onChange={(event) => setName(event.target.value)}
                    placeholder="John Doe"
                    autoComplete="name"
                    required
                  />
                </div>
              </label>
            )}

            <label className="field">
              <span>Email address</span>
              <div className="input-wrap">
                <Icon name="mail" size={17} />
                <input
                  type="email"
                  value={email}
                  onChange={(event) => setEmail(event.target.value)}
                  placeholder="you@example.com"
                  autoComplete="email"
                  required
                />
              </div>
            </label>

            <label className="field">
              <span>Password</span>
              <div className="input-wrap">
                <Icon name="lock" size={17} />
                <input
                  type={showPassword ? 'text' : 'password'}
                  value={password}
                  onChange={(event) => setPassword(event.target.value)}
                  placeholder={isRegister ? 'At least 6 characters' : '••••••••'}
                  autoComplete={isRegister ? 'new-password' : 'current-password'}
                  minLength={6}
                  required
                />
                <button
                  type="button"
                  className="input-toggle"
                  onClick={() => setShowPassword((value) => !value)}
                  aria-label={showPassword ? 'Hide password' : 'Show password'}
                >
                  <Icon name={showPassword ? 'eye-off' : 'eye'} size={17} />
                </button>
              </div>
            </label>

            <button className="btn btn-primary btn-block auth-submit" type="submit" disabled={submitting}>
              {submitting ? (
                <>
                  <InlineSpinner />
                  Please wait…
                </>
              ) : (
                <>
                  {isRegister ? 'Create account' : 'Sign in'}
                  <Icon name="arrow-right" size={17} />
                </>
              )}
            </button>
          </form>

          <p className="auth-switch">
            {isRegister ? (
              <>
                Already have an account? <Link to="/login">Sign in</Link>
              </>
            ) : (
              <>
                New to Apothecary Express? <Link to="/register">Create an account</Link>
              </>
            )}
          </p>

          {import.meta.env.DEV && (
            <div className="demo-box">
              <div className="demo-head">
                <Icon name="shield" size={16} />
                <strong>Demo administrator</strong>
              </div>
              <div className="demo-row">
                <span>{DEMO_ADMIN.email}</span>
                <span>{DEMO_ADMIN.password}</span>
              </div>
              <button type="button" className="btn btn-soft btn-sm btn-block" onClick={fillDemo}>
                Use demo credentials
              </button>
            </div>
          )}

          <Link to="/catalog" className="auth-back">
            <Icon name="arrow-right" size={15} />
            Continue browsing as guest
          </Link>
        </div>
      </section>
    </div>
  );
}
