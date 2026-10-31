import { Link } from 'react-router-dom';
import EmptyState from '../components/EmptyState';
import Icon from '../components/Icons';

export default function NotFoundPage() {
  return (
    <div className="page">
      <EmptyState
        icon="🧭"
        title="Page not found"
        message="The page you are looking for does not exist or has moved."
        action={
          <Link to="/catalog" className="btn btn-primary">
            <Icon name="home" size={17} />
            Back to catalog
          </Link>
        }
      />
    </div>
  );
}
