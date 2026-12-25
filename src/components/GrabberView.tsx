import React, { useEffect, useMemo, useState } from 'react';
import {
  CheckSquare,
  Download,
  Grid,
  List,
  Loader2,
  Magnet,
  Search,
  Square,
} from 'lucide-react';
import type { GrabbedFile, GrabberFileType } from '../types';

const TYPE_OPTIONS: { id: GrabberFileType; label: string; defaultOn: boolean }[] = [
  { id: 'video', label: 'Videos', defaultOn: true },
  { id: 'subtitle', label: 'Subtitles', defaultOn: true },
  { id: 'audio', label: 'Audio', defaultOn: true },
  { id: 'image', label: 'Images', defaultOn: true },
  { id: 'document', label: 'Documents', defaultOn: true },
  { id: 'compressed', label: 'Compressed', defaultOn: true },
  { id: 'program', label: 'Programs', defaultOn: true },
  { id: 'torrent', label: 'Torrents', defaultOn: false },
  { id: 'other', label: 'Other', defaultOn: false },
];

interface GrabberViewProps {
  initialUrl: string;
  onSendToDownloads: (files: GrabbedFile[], startPaused: boolean) => void;
}

export const GrabberView: React.FC<GrabberViewProps> = ({
  initialUrl,
  onSendToDownloads,
}) => {
  const [urlInput, setUrlInput] = useState(initialUrl || 'https://www.wikipedia.org');
  const [depth, setDepth] = useState<1 | 2>(1);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [results, setResults] = useState<GrabbedFile[]>([]);
  const [pagesScanned, setPagesScanned] = useState(0);
  const [enabledTypes, setEnabledTypes] = useState<Set<GrabberFileType>>(
    () => new Set(TYPE_OPTIONS.filter((t) => t.defaultOn).map((t) => t.id)),
  );
  const [customExt, setCustomExt] = useState('');
  const [search, setSearch] = useState('');
  const [viewMode, setViewMode] = useState<'list' | 'grid'>('list');
  const [selectedUrls, setSelectedUrls] = useState<Set<string>>(new Set());

  useEffect(() => {
    if (initialUrl) setUrlInput(initialUrl);
  }, [initialUrl]);

  const handleScan = async (e?: React.FormEvent) => {
    if (e) e.preventDefault();
    const target = urlInput.trim();
    if (!target) return;
    const normalized = /^https?:\/\//i.test(target) ? target : `https://${target}`;
    setLoading(true);
    setError(null);
    setSelectedUrls(new Set());
    try {
      const res = await fetch(
        `/api/grab?url=${encodeURIComponent(normalized)}&depth=${depth}`,
      );
      const payload = await res.json();
      if (!res.ok) throw new Error(payload.error || 'Scan failed');
      setResults(payload.files || []);
      setPagesScanned(payload.pagesScanned || 1);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Unable to scan page');
    } finally {
      setLoading(false);
    }
  };

  const customExtSet = useMemo(() => {
    const items = customExt
      .split(/[,\s]+/)
      .map((s) => s.replace(/^\./, '').trim().toLowerCase())
      .filter(Boolean);
    return new Set(items);
  }, [customExt]);

  const filtered = useMemo(() => {
    const q = search.trim().toLowerCase();
    return results.filter((f) => {
      if (customExtSet.size > 0) {
        if (!customExtSet.has(f.extension.toLowerCase())) return false;
      } else if (!enabledTypes.has(f.type)) {
        return false;
      }
      if (!q) return true;
      return f.filename.toLowerCase().includes(q) || f.url.toLowerCase().includes(q);
    });
  }, [results, enabledTypes, customExtSet, search]);

  const toggleType = (id: GrabberFileType) => {
    setEnabledTypes((prev) => {
      const next = new Set(prev);
      if (next.has(id)) next.delete(id);
      else next.add(id);
      return next;
    });
  };

  const toggleSelect = (url: string) => {
    setSelectedUrls((prev) => {
      const next = new Set(prev);
      if (next.has(url)) next.delete(url);
      else next.add(url);
      return next;
    });
  };

  const selectAllFiltered = () => {
    setSelectedUrls(new Set(filtered.map((f) => f.url)));
  };

  const invertSelection = () => {
    setSelectedUrls((prev) => {
      const next = new Set<string>();
      for (const f of filtered) {
        if (!prev.has(f.url)) next.add(f.url);
      }
      return next;
    });
  };

  const selectedFiles = filtered.filter((f) => selectedUrls.has(f.url));

  return (
    <div className="h-full overflow-y-auto px-4 py-6 sm:px-8">
      <div className="mx-auto max-w-5xl space-y-6">
        <div>
          <h1 className="text-2xl font-bold tracking-tight">Grabber</h1>
          <p className="text-sm cb-text-muted">
            Scan any webpage for images, videos, subtitles, audio, documents, archives, and programs.
          </p>
        </div>

        <form onSubmit={handleScan} className="rounded-2xl cb-panel p-4 space-y-3">
          <div className="flex flex-col gap-2 sm:flex-row">
            <input
              type="text"
              value={urlInput}
              onChange={(e) => setUrlInput(e.target.value)}
              placeholder="https://example.com"
              required
              className="flex-1 rounded-xl cb-input px-3 py-2 text-sm"
            />
            <select
              value={depth}
              onChange={(e) => setDepth(Number(e.target.value) as 1 | 2)}
              aria-label="Scan depth"
              className="rounded-xl cb-input px-3 py-2 text-sm"
            >
              <option value={1} style={{ color: '#111' }}>Depth 1 (This page)</option>
              <option value={2} style={{ color: '#111' }}>Depth 2 (Follow same-site links)</option>
            </select>
            <button
              type="submit"
              disabled={loading}
              className="inline-flex items-center justify-center gap-1.5 rounded-xl cb-btn-primary px-4 py-2 text-sm font-semibold disabled:opacity-60"
            >
              {loading ? <Loader2 size={15} className="animate-spin" /> : <Magnet size={15} />}
              {loading ? 'Scanning…' : 'Scan Page'}
            </button>
          </div>

          <div className="flex flex-wrap gap-1.5">
            {TYPE_OPTIONS.map((t) => {
              const active = enabledTypes.has(t.id) && customExtSet.size === 0;
              return (
                <button
                  key={t.id}
                  type="button"
                  onClick={() => toggleType(t.id)}
                  className={`rounded-xl px-2.5 py-1 text-xs font-medium transition ${
                    active ? 'cb-btn-primary' : 'border cb-border cb-text-muted'
                  }`}
                >
                  {t.label}
                </button>
              );
            })}
          </div>

          <div className="flex flex-col gap-2 sm:flex-row sm:items-center">
            <div className="relative flex-1">
              <Search size={14} className="pointer-events-none absolute left-3 top-1/2 -translate-y-1/2 cb-text-muted" />
              <input
                type="text"
                placeholder="Search filenames or URLs…"
                value={search}
                onChange={(e) => setSearch(e.target.value)}
                className="w-full rounded-xl cb-input py-1.5 pl-8 pr-3 text-xs"
              />
            </div>
            <input
              type="text"
              placeholder="Custom extensions (e.g. pdf, mp4, svg)"
              value={customExt}
              onChange={(e) => setCustomExt(e.target.value)}
              className="w-full rounded-xl cb-input px-3 py-1.5 text-xs sm:w-64"
            />
          </div>
        </form>

        {error && (
          <div className="rounded-2xl border border-red-400/40 bg-red-500/10 p-4 text-sm text-red-500">
            {error}
          </div>
        )}

        <div className="flex flex-wrap items-center justify-between gap-2 text-xs">
          <div className="flex flex-wrap items-center gap-2">
            <span className="font-medium cb-text-muted">
              {filtered.length} shown{pagesScanned > 0 ? ` · ${pagesScanned} page(s) scanned` : ''}
            </span>
            {filtered.length > 0 && (
              <>
                <button type="button" onClick={selectAllFiltered} className="rounded-lg px-2 py-1 cb-btn-ghost">
                  Select All
                </button>
                <button type="button" onClick={() => setSelectedUrls(new Set())} className="rounded-lg px-2 py-1 cb-btn-ghost">
                  Deselect
                </button>
                <button type="button" onClick={invertSelection} className="rounded-lg px-2 py-1 cb-btn-ghost">
                  Invert
                </button>
              </>
            )}
          </div>
          <div className="flex items-center gap-2">
            {selectedFiles.length > 0 && (
              <>
                <button
                  type="button"
                  onClick={() => onSendToDownloads(selectedFiles, true)}
                  className="rounded-xl border cb-border px-3 py-1.5 font-medium cb-btn-ghost"
                >
                  Add Paused ({selectedFiles.length})
                </button>
                <button
                  type="button"
                  onClick={() => onSendToDownloads(selectedFiles, false)}
                  className="inline-flex items-center gap-1 rounded-xl cb-btn-primary px-3 py-1.5 font-semibold"
                >
                  <Download size={13} />
                  Download ({selectedFiles.length})
                </button>
              </>
            )}
            <button
              type="button"
              onClick={() => setViewMode(viewMode === 'list' ? 'grid' : 'list')}
              className="rounded-lg p-1.5 cb-btn-ghost cb-text-muted"
              title="Toggle list / grid"
            >
              {viewMode === 'list' ? <Grid size={15} /> : <List size={15} />}
            </button>
          </div>
        </div>

        {filtered.length === 0 && !loading ? (
          <div className="rounded-2xl border border-dashed cb-border p-10 text-center text-sm cb-text-muted">
            Enter a webpage URL and click <strong>Scan Page</strong> to list downloadable files.
          </div>
        ) : viewMode === 'grid' ? (
          <div className="grid grid-cols-2 gap-3 sm:grid-cols-4">
            {filtered.map((file) => {
              const selected = selectedUrls.has(file.url);
              return (
                <button
                  key={file.url}
                  type="button"
                  onClick={() => toggleSelect(file.url)}
                  className={`flex flex-col gap-2 rounded-2xl border p-3 text-left transition ${
                    selected ? '' : 'cb-panel'
                  }`}
                  style={
                    selected
                      ? { backgroundColor: 'var(--cb-surface)', borderColor: 'var(--cb-primary)' }
                      : undefined
                  }
                >
                  <div className="flex items-center justify-between text-[11px] font-semibold uppercase cb-text-muted">
                    <span>{file.extension || file.type}</span>
                    {selected ? <CheckSquare size={14} style={{ color: 'var(--cb-primary)' }} /> : <Square size={14} />}
                  </div>
                  {file.type === 'image' && (
                    <div className="aspect-video w-full overflow-hidden rounded-lg bg-black/5">
                      <img
                        src={file.url}
                        alt={file.filename}
                        className="h-full w-full object-cover"
                        loading="lazy"
                      />
                    </div>
                  )}
                  <span className="truncate text-xs font-medium">{file.filename}</span>
                </button>
              );
            })}
          </div>
        ) : (
          <div className="space-y-2">
            {filtered.map((file) => {
              const selected = selectedUrls.has(file.url);
              return (
                <div
                  key={file.url}
                  className="flex items-center gap-3 rounded-2xl border px-4 py-3 transition cb-panel"
                  style={
                    selected
                      ? { backgroundColor: 'var(--cb-surface)', borderColor: 'var(--cb-primary)' }
                      : undefined
                  }
                >
                  <button type="button" onClick={() => toggleSelect(file.url)} className="shrink-0">
                    {selected ? (
                      <CheckSquare size={17} style={{ color: 'var(--cb-primary)' }} />
                    ) : (
                      <Square size={17} className="cb-text-muted" />
                    )}
                  </button>
                  <div className="min-w-0 flex-1">
                    <div className="truncate text-sm font-semibold">{file.filename}</div>
                    <div className="truncate font-mono text-xs cb-text-muted">{file.url}</div>
                  </div>
                  <span className="shrink-0 rounded-lg px-2 py-0.5 text-[11px] font-semibold uppercase cb-surface">
                    {file.extension || file.type}
                  </span>
                  <button
                    type="button"
                    onClick={() => onSendToDownloads([file], false)}
                    className="rounded-lg p-2 cb-text-muted cb-btn-ghost"
                    title="Send to Downloads"
                  >
                    <Download size={14} />
                  </button>
                </div>
              );
            })}
          </div>
        )}
      </div>
    </div>
  );
};
