import { formatCurrency, getCategoryMeta, stockLevel } from '../utils';
import Icon from './Icons';

export default function MedicineCard({ medicine, onOpen, onAdd }) {
  const meta = getCategoryMeta(medicine.category);
  const stock = stockLevel(medicine.stockQuantity);
  const outOfStock = medicine.stockQuantity === 0;

  const handleKeyDown = (event) => {
    if (event.key === 'Enter' || event.key === ' ') {
      event.preventDefault();
      onOpen();
    }
  };

  return (
    <article
      className={`medicine-card${outOfStock ? ' is-out' : ''}`}
      onClick={onOpen}
      onKeyDown={handleKeyDown}
      role="button"
      tabIndex={0}
      aria-label={`View ${medicine.name}`}
    >
      <div className={`med-visual tone-${meta.tone}`}>
        <span className="med-emoji" aria-hidden="true">
          {meta.emoji}
        </span>
        {medicine.prescriptionRequired && <span className="rx-badge">Rx</span>}
        <span className="med-shine" aria-hidden="true" />
      </div>

      <div className="med-body">
        <div className="med-top">
          <span className="category-tag">{medicine.category}</span>
        </div>

        <h3 className="med-name">{medicine.name}</h3>

        <div className="stock-block">
          <span className={`stock-label ${stock.className}`}>{stock.label}</span>
          <div className="stock-bar">
            <span className={`stock-fill ${stock.className}`} style={{ width: `${stock.percent}%` }} />
          </div>
        </div>

        <div className="med-foot">
          <div className="price">
            {formatCurrency(medicine.price)}
            <small> / pack</small>
          </div>
          <button
            type="button"
            className="btn btn-primary btn-sm add-btn"
            disabled={outOfStock}
            onClick={(event) => {
              event.stopPropagation();
              onAdd();
            }}
          >
            {outOfStock ? (
              'Sold out'
            ) : (
              <>
                <Icon name="plus" size={15} />
                Add
              </>
            )}
          </button>
        </div>
      </div>
    </article>
  );
}
