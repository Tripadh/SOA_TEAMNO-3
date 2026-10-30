export function CatalogSkeleton({ count = 8 }) {
  return (
    <div className="catalog-grid" aria-hidden="true">
      {Array.from({ length: count }).map((_, index) => (
        <div className="skeleton-card" key={index}>
          <div className="skeleton skeleton-visual" />
          <div className="skeleton skeleton-line w40" />
          <div className="skeleton skeleton-line w80" />
          <div className="skeleton skeleton-line w60" />
          <div className="skeleton skeleton-line w30" />
        </div>
      ))}
    </div>
  );
}

export function PageLoader({ label = 'Loading…' }) {
  return (
    <div className="page-loader">
      <span className="spinner" />
      <p>{label}</p>
    </div>
  );
}

export function InlineSpinner() {
  return <span className="spinner spinner-sm" aria-hidden="true" />;
}
