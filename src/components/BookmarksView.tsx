import React, { useMemo, useState } from 'react';
import {
  Bookmark,
  Download,
  ExternalLink,
  FolderPlus,
  Plus,
  Search,
  Trash2,
} from 'lucide-react';
import type { BookmarkFolder, BookmarkItem } from '../types';
import { exportBookmarksToHtml, getDisplayHost } from '../utils/browser';

interface BookmarksViewProps {
  bookmarks: BookmarkItem[];
  folders: BookmarkFolder[];
  onAddBookmark: (title: string, url: string, folderId: string | null) => void;
  onDeleteBookmark: (id: string) => void;
  onAddFolder: (name: string) => void;
  onDeleteFolder: (id: string) => void;
  onOpenUrl: (url: string, inNewTab?: boolean) => void;
}

export const BookmarksView: React.FC<BookmarksViewProps> = ({
  bookmarks,
  folders,
  onAddBookmark,
  onDeleteBookmark,
  onAddFolder,
  onDeleteFolder,
  onOpenUrl,
}) => {
  const [search, setSearch] = useState('');
  const [selectedFolder, setSelectedFolder] = useState<string>('all');
  const [newTitle, setNewTitle] = useState('');
  const [newUrl, setNewUrl] = useState('');
  const [newFolderId, setNewFolderId] = useState<string>('');
  const [folderName, setFolderName] = useState('');
  const [showAdd, setShowAdd] = useState(false);

  const filtered = useMemo(() => {
    const q = search.trim().toLowerCase();
    return bookmarks.filter((b) => {
      if (selectedFolder === 'unfiled' && b.folderId !== null) return false;
      if (selectedFolder !== 'all' && selectedFolder !== 'unfiled' && b.folderId !== selectedFolder) {
        return false;
      }
      if (!q) return true;
      return b.title.toLowerCase().includes(q) || b.url.toLowerCase().includes(q);
    });
  }, [bookmarks, search, selectedFolder]);

  const handleAdd = (e: React.FormEvent) => {
    e.preventDefault();
    if (!newUrl.trim()) return;
    const url = /^https?:\/\//i.test(newUrl.trim()) ? newUrl.trim() : `https://${newUrl.trim()}`;
    onAddBookmark(newTitle.trim() || getDisplayHost(url), url, newFolderId || null);
    setNewTitle('');
    setNewUrl('');
    setShowAdd(false);
  };

  const handleAddFolder = (e: React.FormEvent) => {
    e.preventDefault();
    if (!folderName.trim()) return;
    onAddFolder(folderName.trim());
    setFolderName('');
  };

  const handleExport = () => {
    const html = exportBookmarksToHtml(bookmarks);
    const blob = new Blob([html], { type: 'text/html' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = 'clint-bookmarks.html';
    a.click();
    URL.revokeObjectURL(url);
  };

  return (
    <div className="h-full overflow-y-auto px-4 py-6 sm:px-8">
      <div className="mx-auto max-w-4xl space-y-6">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div>
            <h1 className="text-2xl font-bold tracking-tight">Bookmarks</h1>
            <p className="text-sm cb-text-muted">{bookmarks.length} saved links</p>
          </div>
          <div className="flex items-center gap-2">
            <button
              type="button"
              onClick={handleExport}
              className="inline-flex items-center gap-1.5 rounded-xl border cb-border px-3 py-2 text-xs font-medium cb-btn-ghost"
            >
              <Download size={14} />
              Export HTML
            </button>
            <button
              type="button"
              onClick={() => setShowAdd((v) => !v)}
              className="inline-flex items-center gap-1.5 rounded-xl cb-btn-primary px-3.5 py-2 text-xs font-semibold"
            >
              <Plus size={14} />
              Add Bookmark
            </button>
          </div>
        </div>

        {showAdd && (
          <form onSubmit={handleAdd} className="grid gap-2 rounded-2xl cb-panel p-4 sm:grid-cols-4">
            <input
              type="text"
              placeholder="Title"
              value={newTitle}
              onChange={(e) => setNewTitle(e.target.value)}
              className="rounded-xl cb-input px-3 py-2 text-sm"
            />
            <input
              type="text"
              placeholder="https://example.com"
              value={newUrl}
              onChange={(e) => setNewUrl(e.target.value)}
              required
              className="rounded-xl cb-input px-3 py-2 text-sm sm:col-span-2"
            />
            <div className="flex gap-2">
              <select
                value={newFolderId}
                onChange={(e) => setNewFolderId(e.target.value)}
                className="min-w-0 flex-1 rounded-xl cb-input px-2 py-2 text-xs"
              >
                <option value="">Unfiled</option>
                {folders.map((f) => (
                  <option key={f.id} value={f.id}>
                    {f.name}
                  </option>
                ))}
              </select>
              <button type="submit" className="rounded-xl cb-btn-primary px-3 py-2 text-xs font-semibold">
                Save
              </button>
            </div>
          </form>
        )}

        <div className="flex flex-col gap-3 sm:flex-row sm:items-center sm:justify-between">
          <div className="relative flex-1 max-w-md">
            <Search size={15} className="pointer-events-none absolute left-3 top-1/2 -translate-y-1/2 cb-text-muted" />
            <input
              type="text"
              placeholder="Search bookmarks…"
              value={search}
              onChange={(e) => setSearch(e.target.value)}
              className="w-full rounded-xl cb-input py-2 pl-9 pr-3 text-sm"
            />
          </div>
          <form onSubmit={handleAddFolder} className="flex items-center gap-2">
            <input
              type="text"
              placeholder="New folder…"
              value={folderName}
              onChange={(e) => setFolderName(e.target.value)}
              className="w-36 rounded-xl cb-input px-3 py-1.5 text-xs"
            />
            <button
              type="submit"
              className="inline-flex items-center gap-1 rounded-xl border cb-border px-2.5 py-1.5 text-xs font-medium cb-btn-ghost"
            >
              <FolderPlus size={13} />
              Add
            </button>
          </form>
        </div>

        <div className="flex flex-wrap gap-2">
          <button
            type="button"
            onClick={() => setSelectedFolder('all')}
            className={`rounded-xl px-3 py-1.5 text-xs font-medium transition ${
              selectedFolder === 'all' ? 'cb-btn-primary' : 'cb-panel cb-text-muted'
            }`}
          >
            All ({bookmarks.length})
          </button>
          <button
            type="button"
            onClick={() => setSelectedFolder('unfiled')}
            className={`rounded-xl px-3 py-1.5 text-xs font-medium transition ${
              selectedFolder === 'unfiled' ? 'cb-btn-primary' : 'cb-panel cb-text-muted'
            }`}
          >
            Unfiled
          </button>
          {folders.map((folder) => (
            <div key={folder.id} className="inline-flex items-center gap-1">
              <button
                type="button"
                onClick={() => setSelectedFolder(folder.id)}
                className={`rounded-xl px-3 py-1.5 text-xs font-medium transition ${
                  selectedFolder === folder.id ? 'cb-btn-primary' : 'cb-panel cb-text-muted'
                }`}
              >
                {folder.name}
              </button>
              <button
                type="button"
                onClick={() => {
                  onDeleteFolder(folder.id);
                  if (selectedFolder === folder.id) setSelectedFolder('all');
                }}
                aria-label={`Delete folder ${folder.name}`}
                className="rounded-lg p-1 cb-text-muted hover:text-red-500"
              >
                <Trash2 size={12} />
              </button>
            </div>
          ))}
        </div>

        <div className="space-y-2">
          {filtered.length === 0 ? (
            <div className="rounded-2xl border border-dashed cb-border p-10 text-center text-sm cb-text-muted">
              No bookmarks match your filter.
            </div>
          ) : (
            filtered.map((item) => {
              const folder = folders.find((f) => f.id === item.folderId);
              return (
                <div
                  key={item.id}
                  className="flex items-center gap-3 rounded-2xl cb-panel px-4 py-3"
                >
                  <div
                    className="flex h-9 w-9 shrink-0 items-center justify-center rounded-xl"
                    style={{ backgroundColor: 'var(--cb-surface)', color: 'var(--cb-primary)' }}
                  >
                    <Bookmark size={16} />
                  </div>
                  <button
                    type="button"
                    onClick={() => onOpenUrl(item.url)}
                    className="min-w-0 flex-1 text-left"
                  >
                    <div className="truncate text-sm font-semibold">{item.title}</div>
                    <div className="truncate font-mono text-xs cb-text-muted">
                      {item.url}
                      {folder ? ` · ${folder.name}` : ''}
                    </div>
                  </button>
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
                    onClick={() => onDeleteBookmark(item.id)}
                    title="Delete bookmark"
                    className="rounded-lg p-2 cb-text-muted cb-btn-ghost hover:text-red-500"
                  >
                    <Trash2 size={14} />
                  </button>
                </div>
              );
            })
          )}
        </div>
      </div>
    </div>
  );
};
