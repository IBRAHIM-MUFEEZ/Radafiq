import React, { useMemo, useState } from 'react';
import { ChevronDown, ChevronUp } from 'lucide-react';
import { AccountOption } from '../types/models';
import { useApp } from '../context/AppContext';

export default function AccountPicker({ options, value, onChange, placeholder = 'Select account' }: {
  options: AccountOption[];
  placeholder?: string;
  value: string;
  onChange: React.ChangeEventHandler<HTMLSelectElement>;
}) {
  const [expanded, setExpanded] = useState(false);
  const { customers } = useApp();
  const frequency = useMemo(() => {
    const counts = new Map<string, number>();
    function count(id: string) {
      if (id) counts.set(id, (counts.get(id) ?? 0) + 1);
    }
    for (const customer of customers) {
      customer.transactions.forEach(entry => count(entry.accountId));
      customer.savingsEntries.forEach(entry => count(entry.bankAccountId));
    }
    return counts;
  }, [customers]);
  const frequent = options.filter(option => frequency.has(option.id))
    .sort((a, b) => frequency.get(b.id)! - frequency.get(a.id)!);
  const others = options.filter(option => !frequency.has(option.id));
  const expandable = frequent.length > 0 && others.length > 0;
  return <div>
    <select aria-label="Account" className="form-select" value={value} onChange={onChange}>
      <option value="">{placeholder}</option>
      {frequent.length > 0 && <optgroup label="Frequently used">
        {frequent.map(item => <option key={item.id} value={item.id}>{item.name}</option>)}
      </optgroup>}
      {others.filter(item => expanded || !expandable || item.id === value)
        .map(item => <option key={item.id} value={item.id}>{item.name}</option>)}
    </select>
    {expandable && <button className="btn btn-ghost btn-sm" type="button" aria-expanded={expanded}
      onClick={() => setExpanded(!expanded)}>
      {expanded ? <ChevronUp size={16}/> : <ChevronDown size={16}/>}
      {expanded ? 'Show fewer' : 'Show more accounts'}
    </button>}
  </div>;
}
