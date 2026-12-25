import React, { useMemo, useState } from 'react';
import { Clock, ExternalLink, Search, Trash2 } from 'lucide-react';
import type { HistoryItem } from '../types';
import { formatRelativeTime } from '../utils/browser';

interface HistoryViewProps {
  history: HistoryItem[];
  onOpenUrl: (url: string, inNewTab?: boolean) => void;
  onDeleteItem: (id: string) => void;
  onClearAll: () => void;
}

export const HistoryView: React.FC<HistoryViewProps> = ({
  history,
  onOpenUrl,
  onDeleteItem,
  onClearAll,
}) => {
  const [search, setSearch] = useState('');

  const filtered = useMemo(() => {
    const q = search.trim().toLowerCase();
    return history.filter((item) => {
      if (!q) return true;
      return item.title.toLowerCase().includes(q) || item.url.toLowerCase().includes(q);
    });
  }, [history, search]);

  return (
    <div className="h-full overflow-y-auto px-4 py-6 sm:px-8">
      <div className="mx-auto max-w-4xl space-y-6">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div>
            <h1 className="text-2xl font-bold tracking-tight">History</h1>
            <p className="text-sm cb-text-muted">
              {history.length} visited pages (Incognito visits are never recorded)
            </p>
          </div>
          {history.length > 0 && (
            <button
              type="button"
              onClick={onClearAll}
              className="inline-flex items-center gap-1.5 rounded-xl border cb-border px-3 py-2 text-xs font-medium text-red-500 cb-btn-ghost"
            >
              <Trash2 size={14} />
              Clear History
            </button>
          )}
        </div>

        <div className="relative max-w-md">
          <Search size={15} className="pointer-events-none absolute left-3 top-1/2 -translate-y-1/2 cb-text-muted" />
          <input
            type="text"
            placeholder="Search history…"
            value={search}
            onChange={(e) => setSearch(e.target.value)}
            className="w-full rounded-xl cb-input py-2 pl-9 pr-3 text-sm"
          />
        </div>

        <div className="space-y-2">
          {filtered.length === 0 ? (
            <div className="rounded-2xl border border-dashed cb-border p-10 text-center text-sm cb-text-muted">
              No browsing history yet.
            </div>
          ) : (
            filtered.map((item) => (
              <div
                key={item.id}
                className="flex items-center gap-3 rounded-2xl cb-panel px-4 py-3"
              >
                <div
                  className="flex h-9 w-9 shrink-0 items-center justify-center rounded-xl"
                  style={{ backgroundColor: 'var(--cb-surface)', color: 'var(--cb-primary)' }}
                >
                  <Clock size={16} />
                </div>
                <button
                  type="button"
                  onClick={() => onOpenUrl(item.url)}
                  className="min-w-0 flex-1 text-left"
                >
                  <div className="truncate text-sm font-semibold">{item.title || item.url}</div>
                  <div className="truncate font-mono text-xs cb-text-muted">{item.url}</div>
                </button>
                <span className="hidden shrink-0 text-xs cb-text-muted sm:inline">
                  {formatRelativeTime(item.visitedAt)}
                </span>
                <button
                  type="button"
                  onClick={() => onOpenUrl(item.url, true)}
                  title="Open in new tab"
                  className="rounded-lg p-2 cb-text-muted cb-btn-ghost"
                >
                  <ExternalLink size={14} />
                </button>
                <button
                  type="button"
                  onClick={() => onDeleteItem(item.id)}
                  title="Remove from history"
                  className="rounded-lg p-2 cb-text-muted cb-btn-ghost hover:text-red-500"
                >
                  <Trash2 size={14} />
                </button>
              </div>
            ))
          )}
        </div>
      </div>
    </div>
  );
};
