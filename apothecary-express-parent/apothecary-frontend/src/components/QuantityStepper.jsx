import Icon from './Icons';

export default function QuantityStepper({ value, onChange, min = 1, max = 99, compact = false }) {
  return (
    <div className={`qty-control${compact ? ' compact' : ''}`}>
      <button
        type="button"
        onClick={() => onChange(Math.max(min, value - 1))}
        disabled={value <= min}
        aria-label="Decrease quantity"
      >
        <Icon name="minus" size={15} />
      </button>
      <span aria-live="polite">{value}</span>
      <button
        type="button"
        onClick={() => onChange(Math.min(max, value + 1))}
        disabled={value >= max}
        aria-label="Increase quantity"
      >
        <Icon name="plus" size={15} />
      </button>
    </div>
  );
}
