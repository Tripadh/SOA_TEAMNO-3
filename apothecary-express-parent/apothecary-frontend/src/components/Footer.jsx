import { Link } from 'react-router-dom';
import Icon from './Icons';

export default function Footer() {
  return (
    <footer className="footer">
      <div className="footer-inner">
        <div className="footer-brand">
          <span className="brand-mark small">
            <Icon name="cross" size={15} />
          </span>
          <div>
            <strong>Apothecary Express</strong>
            <p>Service-oriented e-pharmacy platform.</p>
          </div>
        </div>

        <div className="footer-links">
          <Link to="/catalog">Catalog</Link>
          <Link to="/cart">Cart</Link>
          <Link to="/orders">Orders</Link>
          <Link to="/profile">Profile</Link>
        </div>

        <div className="tech-badges" aria-label="Technology stack">
          <span className="tech-badge">Spring Boot</span>
          <span className="tech-badge">Eureka</span>
          <span className="tech-badge">API Gateway</span>
          <span className="tech-badge">JWT</span>
          <span className="tech-badge">React</span>
        </div>
      </div>
      <div className="footer-meta">
        <span>© {new Date().getFullYear()} Apothecary Express · SOA Team Project</span>
        <span className="footer-note">Demo environment — not for real medical use.</span>
      </div>
    </footer>
  );
}
