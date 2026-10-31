import { STATUS_META } from '../utils';

export default function StatusBadge({ status }) {
  const meta = STATUS_META[status] || { label: status, tone: 'pending' };
  return (
    <span className={`status-pill status-${meta.tone}`}>
      <span className="status-dot" />
      {meta.label}
    </span>
  );
}
