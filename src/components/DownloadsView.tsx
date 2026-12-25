import React, { useMemo, useState } from 'react';
import {
  Download,
  ExternalLink,
  Pause,
  Play,
  Plus,
  Search,
  Trash2,
} from 'lucide-react';
import type { DownloadCategory, DownloadItem } from '../types';
import { formatBytes, formatRelativeTime } from '../utils/browser';

const CATEGORIES: ('All' | DownloadCategory)[] = [
  'All',
  'Videos',
  'Images',
  'Audio',
  'Documents',
  'Archives',
  'Apps',
  'Others',
];

interface DownloadsViewProps {
  downloads: DownloadItem[];
  speedLimitKbps: number;
  onChangeSpeedLimit: (kbps: number) => void;
  onAddManualDownload: (url: string) => void;
  onTogglePause: (id: string) => void;
  onRemoveDownload: (id: string) => void;
  onClearCompleted: () => void;
}

export const DownloadsView: React.FC<DownloadsViewProps> = ({
  downloads,
  speedLimitKbps,
  onChangeSpeedLimit,
  onAddManualDownload,
  onTogglePause,
  onRemoveDownload,
  onClearCompleted,
}) => {
  const [selectedCategory, setSelectedCategory] = useState<'All' | DownloadCategory>('All');
  const [search, setSearch] = useState('');
  const [manualUrl, setManualUrl] = useState('');

  const filtered = useMemo(() => {
    const q = search.trim().toLowerCase();
    return downloads.filter((d) => {
      if (selectedCategory !== 'All' && d.category !== selectedCategory) return false;
      if (!q) return true;
      return d.filename.toLowerCase().includes(q) || d.url.toLowerCase().includes(q);
    });
  }, [downloads, selectedCategory, search]);

  const handleManual = (e: React.FormEvent) => {
    e.preventDefault();
    if (!manualUrl.trim()) return;
    const url = /^https?:\/\//i.test(manualUrl.trim())
      ? manualUrl.trim()
      : `https://${manualUrl.trim()}`;
    onAddManualDownload(url);
    setManualUrl('');
  };

  return (
    <div className="h-full overflow-y-auto px-4 py-6 sm:px-8">
      <div className="mx-auto max-w-4xl space-y-6">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div>
            <h1 className="text-2xl font-bold tracking-tight">Downloads</h1>
            <p className="text-sm cb-text-muted">
              {downloads.length} items · Category queue &amp; speed limiter
            </p>
          </div>
          <div className="flex flex-wrap items-center gap-2">
            <label className="inline-flex items-center gap-1.5 rounded-xl cb-panel px-3 py-1.5 text-xs">
              <span className="cb-text-muted">Speed Limit:</span>
              <select
                value={speedLimitKbps}
                onChange={(e) => onChangeSpeedLimit(Number(e.target.value))}
                className="bg-transparent font-medium outline-none"
              >
                <option value={0} style={{ color: '#111' }}>Unlimited</option>
                <option value={512} style={{ color: '#111' }}>512 KB/s</option>
                <option value={2048} style={{ color: '#111' }}>2 MB/s</option>
                <option value={10240} style={{ color: '#111' }}>10 MB/s</option>
              </select>
            </label>
            {downloads.some((d) => d.status === 'COMPLETE') && (
              <button
                type="button"
                onClick={onClearCompleted}
                className="rounded-xl border cb-border px-3 py-1.5 text-xs font-medium cb-btn-ghost"
              >
                Clear Completed
              </button>
            )}
          </div>
        </div>

        <form onSubmit={handleManual} className="flex flex-col gap-2 rounded-2xl cb-panel p-4 sm:flex-row">
          <input
            type="text"
            placeholder="Paste a direct file URL to add to Downloads…"
            value={manualUrl}
            onChange={(e) => setManualUrl(e.target.value)}
            required
            className="flex-1 rounded-xl cb-input px-3 py-2 text-sm"
          />
          <button
            type="submit"
            className="inline-flex items-center justify-center gap-1.5 rounded-xl cb-btn-primary px-4 py-2 text-sm font-semibold"
          >
            <Plus size={15} />
            Add Download
          </button>
        </form>

        <div className="flex flex-col gap-3 sm:flex-row sm:items-center sm:justify-between">
          <div className="flex flex-wrap gap-1.5">
            {CATEGORIES.map((cat) => (
              <button
                key={cat}
                type="button"
                onClick={() => setSelectedCategory(cat)}
                className={`rounded-xl px-2.5 py-1 text-xs font-medium transition ${
                  selectedCategory === cat ? 'cb-btn-primary' : 'cb-panel cb-text-muted'
                }`}
              >
                {cat}
              </button>
            ))}
          </div>
          <div className="relative w-full sm:w-56">
            <Search size={14} className="pointer-events-none absolute left-3 top-1/2 -translate-y-1/2 cb-text-muted" />
            <input
              type="text"
              placeholder="Filter files…"
              value={search}
              onChange={(e) => setSearch(e.target.value)}
              className="w-full rounded-xl cb-input py-1.5 pl-8 pr-3 text-xs"
            />
          </div>
        </div>

        <div className="space-y-2.5">
          {filtered.length === 0 ? (
            <div className="rounded-2xl border border-dashed cb-border p-10 text-center text-sm cb-text-muted">
              No downloads in this category yet. Use the form above or scan a page with Grabber.
            </div>
          ) : (
            filtered.map((item) => (
              <div key={item.id} className="rounded-2xl cb-panel p-4">
                <div className="flex items-start gap-3">
                  <div
                    className="flex h-10 w-10 shrink-0 items-center justify-center rounded-xl"
                    style={{ backgroundColor: 'var(--cb-surface)', color: 'var(--cb-primary)' }}
                  >
                    <Download size={18} />
                  </div>
                  <div className="min-w-0 flex-1">
                    <div className="flex flex-wrap items-center justify-between gap-2">
                      <span className="truncate text-sm font-semibold">{item.filename}</span>
                      <span className="text-[11px] font-semibold uppercase tracking-wide cb-text-muted">
                        {item.status} · {item.category}
                      </span>
                    </div>
                    <div className="mt-0.5 truncate font-mono text-xs cb-text-muted">{item.url}</div>
                    <div className="mt-2 h-1.5 w-full overflow-hidden rounded-full" style={{ backgroundColor: 'var(--cb-address-bar)' }}>
                      <div
                        className="h-full rounded-full transition-all"
                        style={{
                          width: `${item.progress}%`,
                          backgroundColor:
                            item.status === 'COMPLETE' ? 'var(--cb-success)' : 'var(--cb-primary)',
                        }}
                      />
                    </div>
                    <div className="mt-1.5 flex items-center justify-between text-[11px] cb-text-muted">
                      <span>
                        {item.progress}% · {formatBytes(item.sizeBytes)}
                      </span>
                      <span>{formatRelativeTime(item.createdAt)}</span>
                    </div>
                  </div>
                  <div className="flex shrink-0 items-center gap-1">
                    {item.status !== 'COMPLETE' && (
                      <button
                        type="button"
                        onClick={() => onTogglePause(item.id)}
                        title={item.status === 'PAUSED' ? 'Resume' : 'Pause'}
                        className="rounded-lg p-2 cb-text-muted cb-btn-ghost"
                      >
                        {item.status === 'PAUSED' ? <Play size={14} /> : <Pause size={14} />}
                      </button>
                    )}
                    <a
                      href={item.url}
                      target="_blank"
                      rel="noopener noreferrer"
                      download={item.filename}
                      title="Download via browser"
                      className="rounded-lg p-2 cb-text-muted cb-btn-ghost"
                    >
                      <ExternalLink size={14} />
                    </a>
                    <button
                      type="button"
                      onClick={() => onRemoveDownload(item.id)}
                      title="Remove"
                      className="rounded-lg p-2 cb-text-muted cb-btn-ghost hover:text-red-500"
                    >
                      <Trash2 size={14} />
                    </button>
                  </div>
                </div>
              </div>
            ))
          )}
        </div>
      </div>
    </div>
  );
};
