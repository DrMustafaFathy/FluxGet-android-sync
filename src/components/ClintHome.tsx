import React, { useState } from 'react';
import {
  Bookmark,
  Clock,
  Download,
  FileCode2,
  Globe,
  Magnet,
  Plus,
  Search,
  ShieldCheck,
  Trash2,
  X,
} from 'lucide-react';
import { ClintLogo } from './ClintLogo';
import {
  BUILT_IN_SEARCH_ENGINES,
  type AppView,
  type BuiltInSearchEngineKey,
  type HomeSiteTile,
} from '../types';
import { getDisplayHost } from '../utils/browser';

interface ClintHomeProps {
  isIncognito: boolean;
  searchEngine: BuiltInSearchEngineKey;
  onChangeSearchEngine: (engine: BuiltInSearchEngineKey) => void;
  onNavigate: (rawInput: string) => void;
  tiles: HomeSiteTile[];
  onAddTile: (title: string, url: string) => void;
  onRemoveTile: (id: string) => void;
  onOpenView: (view: AppView) => void;
  enabledBlockerCount: number;
  activeDownloadsCount: number;
  bookmarksCount: number;
  quiverGuardEnabled: boolean;
}

export const ClintHome: React.FC<ClintHomeProps> = ({
  isIncognito,
  searchEngine,
  onChangeSearchEngine,
  onNavigate,
  tiles,
  onAddTile,
  onRemoveTile,
  onOpenView,
  enabledBlockerCount,
  activeDownloadsCount,
  bookmarksCount,
  quiverGuardEnabled,
}) => {
  const [query, setQuery] = useState('');
  const [addingTile, setAddingTile] = useState(false);
  const [newTitle, setNewTitle] = useState('');
  const [newUrl, setNewUrl] = useState('');

  const handleSearch = (e: React.FormEvent) => {
    e.preventDefault();
    if (!query.trim()) return;
    onNavigate(query.trim());
    setQuery('');
  };

  const handleAddTileSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    if (!newUrl.trim()) return;
    const formatted = /^https?:\/\//i.test(newUrl.trim())
      ? newUrl.trim()
      : `https://${newUrl.trim()}`;
    onAddTile(newTitle.trim() || getDisplayHost(formatted), formatted);
    setNewTitle('');
    setNewUrl('');
    setAddingTile(false);
  };

  return (
    <div className="h-full overflow-y-auto px-4 py-8 sm:px-8 sm:py-12">
      <div className="mx-auto flex w-full max-w-3xl flex-col items-center gap-8">
        <div className="flex flex-col items-center gap-3 text-center">
          <div
            className="flex h-20 w-20 items-center justify-center rounded-3xl cb-surface shadow-sm"
            title="Clint Browser"
          >
            <ClintLogo size={58} />
          </div>
          <div>
            <h1 className="text-2xl font-bold tracking-tight sm:text-3xl">
              {isIncognito ? 'Incognito Tab' : 'Clint Browser'}
            </h1>
            <p className="mt-1 text-sm cb-text-muted">
              {isIncognito
                ? 'Visits in this tab are excluded from your history.'
                : 'Customizable Layered Internet Navigation Tool'}
            </p>
          </div>
        </div>

        <form onSubmit={handleSearch} className="w-full max-w-xl">
          <div className="flex items-center gap-2 rounded-2xl cb-input px-4 py-2.5 shadow-sm">
            <Search size={18} className="shrink-0 cb-text-muted" />
            <input
              type="text"
              value={query}
              onChange={(e) => setQuery(e.target.value)}
              placeholder={`Search with ${BUILT_IN_SEARCH_ENGINES.find((e) => e.key === searchEngine)?.title ?? 'DuckDuckGo'} or enter URL`}
              className="w-full bg-transparent text-sm outline-none placeholder:opacity-65"
            />
            <select
              value={searchEngine}
              onChange={(e) => onChangeSearchEngine(e.target.value as BuiltInSearchEngineKey)}
              aria-label="Search engine"
              className="shrink-0 rounded-lg bg-transparent px-1.5 py-1 text-xs font-medium cb-text-muted outline-none hover:opacity-100"
            >
              {BUILT_IN_SEARCH_ENGINES.map((engine) => (
                <option key={engine.key} value={engine.key} style={{ color: '#111', background: '#fff' }}>
                  {engine.title}
                </option>
              ))}
            </select>
            <button
              type="submit"
              className="shrink-0 rounded-xl cb-btn-primary px-3.5 py-1.5 text-xs font-semibold transition"
            >
              Go
            </button>
          </div>
        </form>

        <section className="w-full">
          <div className="mb-3 flex items-center justify-between">
            <h2 className="text-xs font-semibold uppercase tracking-wider cb-text-muted">
              Quick Access
            </h2>
            <button
              type="button"
              onClick={() => setAddingTile((v) => !v)}
              className="inline-flex items-center gap-1 rounded-lg px-2.5 py-1 text-xs font-medium cb-btn-ghost transition"
            >
              {addingTile ? <X size={14} /> : <Plus size={14} />}
              {addingTile ? 'Cancel' : 'Add tile'}
            </button>
          </div>

          {addingTile && (
            <form
              onSubmit={handleAddTileSubmit}
              className="mb-4 flex flex-col gap-2 rounded-2xl cb-panel p-4 sm:flex-row"
            >
              <input
                type="text"
                placeholder="Site name (optional)"
                value={newTitle}
                onChange={(e) => setNewTitle(e.target.value)}
                className="flex-1 rounded-xl cb-input px-3 py-2 text-sm"
              />
              <input
                type="text"
                placeholder="https://example.com"
                value={newUrl}
                onChange={(e) => setNewUrl(e.target.value)}
                required
                className="flex-[1.5] rounded-xl cb-input px-3 py-2 text-sm"
              />
              <button
                type="submit"
                className="rounded-xl cb-btn-primary px-4 py-2 text-sm font-medium transition"
              >
                Save
              </button>
            </form>
          )}

          <div className="grid grid-cols-3 gap-3 sm:grid-cols-6">
            {tiles.map((tile) => {
              const host = getDisplayHost(tile.url);
              const letter = (tile.title || host).charAt(0).toUpperCase();
              return (
                <div
                  key={tile.id}
                  className="group relative flex flex-col items-center gap-2 rounded-2xl cb-panel p-3 transition hover:-translate-y-0.5"
                >
                  <button
                    type="button"
                    onClick={() => onRemoveTile(tile.id)}
                    aria-label={`Remove ${tile.title}`}
                    className="absolute right-1.5 top-1.5 hidden rounded-full p-1 cb-text-muted hover:text-red-500 group-hover:flex"
                  >
                    <Trash2 size={12} />
                  </button>
                  <button
                    type="button"
                    onClick={() => onNavigate(tile.url)}
                    className="flex w-full flex-col items-center gap-2 text-center"
                  >
                    <div
                      className="flex h-11 w-11 items-center justify-center rounded-2xl text-base font-bold"
                      style={{ backgroundColor: 'var(--cb-surface)', color: 'var(--cb-primary)' }}
                    >
                      {letter || <Globe size={18} />}
                    </div>
                    <span className="w-full truncate text-xs font-medium">{tile.title}</span>
                  </button>
                </div>
              );
            })}
          </div>
        </section>

        <section className="grid w-full grid-cols-2 gap-3 sm:grid-cols-3">
          <ToolCard
            icon={<Magnet size={18} />}
            title="Grabber"
            subtitle="Scan page files & media"
            onClick={() => onOpenView('grabber')}
          />
          <ToolCard
            icon={<Download size={18} />}
            title="Downloads"
            subtitle={activeDownloadsCount > 0 ? `${activeDownloadsCount} active` : 'Manage downloads'}
            onClick={() => onOpenView('downloads')}
          />
          <ToolCard
            icon={<ShieldCheck size={18} />}
            title="Shields & Blocker"
            subtitle={
              quiverGuardEnabled
                ? `Guard on · ${enabledBlockerCount} lists`
                : `${enabledBlockerCount} lists active`
            }
            onClick={() => onOpenView('blocker')}
          />
          <ToolCard
            icon={<Bookmark size={18} />}
            title="Bookmarks"
            subtitle={`${bookmarksCount} saved`}
            onClick={() => onOpenView('bookmarks')}
          />
          <ToolCard
            icon={<Clock size={18} />}
            title="History"
            subtitle="Recent browsing"
            onClick={() => onOpenView('history')}
          />
          <ToolCard
            icon={<FileCode2 size={18} />}
            title="User Scripts"
            subtitle="Tampermonkey-style rules"
            onClick={() => onOpenView('scripts')}
          />
        </section>
      </div>
    </div>
  );
};

const ToolCard: React.FC<{
  icon: React.ReactNode;
  title: string;
  subtitle: string;
  onClick: () => void;
}> = ({ icon, title, subtitle, onClick }) => (
  <button
    type="button"
    onClick={onClick}
    className="flex items-start gap-3 rounded-2xl cb-panel p-4 text-left transition hover:-translate-y-0.5"
  >
    <div
      className="flex h-9 w-9 shrink-0 items-center justify-center rounded-xl"
      style={{ backgroundColor: 'var(--cb-surface)', color: 'var(--cb-primary)' }}
    >
      {icon}
    </div>
    <div className="min-w-0">
      <div className="truncate text-sm font-semibold">{title}</div>
      <div className="truncate text-xs cb-text-muted">{subtitle}</div>
    </div>
  </button>
);
