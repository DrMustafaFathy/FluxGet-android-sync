import React from 'react';
import { EyeOff, Pin, Plus, X } from 'lucide-react';
import type { BrowserProfile, BrowserTab } from '../types';
import { getDisplayHost } from '../utils/browser';

interface TabDrawerProps {
  open: boolean;
  onClose: () => void;
  tabs: BrowserTab[];
  activeTabId: string;
  profiles: BrowserProfile[];
  onSelectTab: (id: string) => void;
  onCloseTab: (id: string) => void;
  onTogglePin: (id: string) => void;
  onNewTab: (incognito: boolean) => void;
}

export const TabDrawer: React.FC<TabDrawerProps> = ({
  open,
  onClose,
  tabs,
  activeTabId,
  profiles,
  onSelectTab,
  onCloseTab,
  onTogglePin,
  onNewTab,
}) => {
  if (!open) return null;

  const normalTabs = tabs.filter((t) => !t.isIncognito);
  const incognitoTabs = tabs.filter((t) => t.isIncognito);

  const renderGroup = (label: string, group: BrowserTab[], isIncognito: boolean) => (
    <div>
      <div className="mb-2 flex items-center justify-between px-1">
        <span className="text-[11px] font-semibold uppercase tracking-wider cb-text-muted">
          {label} ({group.length})
        </span>
        <button
          type="button"
          onClick={() => {
            onNewTab(isIncognito);
            onClose();
          }}
          className="inline-flex items-center gap-1 rounded-lg px-2 py-1 text-xs font-medium cb-btn-ghost"
        >
          {isIncognito ? <EyeOff size={12} /> : <Plus size={12} />}
          {isIncognito ? 'New Incognito' : 'New Tab'}
        </button>
      </div>
      {group.length === 0 ? (
        <p className="rounded-xl border border-dashed cb-border px-3 py-4 text-center text-xs cb-text-muted">
          No {isIncognito ? 'incognito' : 'normal'} tabs open
        </p>
      ) : (
        <div className="space-y-1.5">
          {group.map((tab) => {
            const active = tab.id === activeTabId;
            const profile = profiles.find((p) => p.id === tab.profileId);
            return (
              <div
                key={tab.id}
                className={`flex items-center gap-2 rounded-xl border px-3 py-2.5 transition ${
                  active ? 'border-transparent' : 'cb-border cb-panel'
                }`}
                style={
                  active
                    ? { backgroundColor: 'var(--cb-surface)', borderColor: 'var(--cb-primary)' }
                    : undefined
                }
              >
                <button
                  type="button"
                  onClick={() => {
                    onSelectTab(tab.id);
                    onClose();
                  }}
                  className="flex min-w-0 flex-1 items-center gap-2.5 text-left"
                >
                  <span
                    className="h-2.5 w-2.5 shrink-0 rounded-full"
                    style={{ backgroundColor: tab.isIncognito ? '#6B7280' : profile?.color || '#7053B5' }}
                    title={tab.isIncognito ? 'Incognito' : profile?.name || 'Personal'}
                  />
                  <div className="min-w-0 flex-1">
                    <div className="truncate text-sm font-medium">{tab.title || 'New Tab'}</div>
                    <div className="truncate font-mono text-[11px] cb-text-muted">
                      {tab.url ? getDisplayHost(tab.url) : 'Clint Home'}
                    </div>
                  </div>
                </button>
                <button
                  type="button"
                  onClick={() => onTogglePin(tab.id)}
                  title={tab.isPinned ? 'Unpin tab' : 'Pin tab'}
                  className={`rounded-lg p-1.5 cb-btn-ghost ${tab.isPinned ? '' : 'cb-text-muted'}`}
                  style={tab.isPinned ? { color: 'var(--cb-primary)' } : undefined}
                >
                  <Pin size={13} />
                </button>
                <button
                  type="button"
                  onClick={() => onCloseTab(tab.id)}
                  title="Close tab"
                  className="rounded-lg p-1.5 cb-text-muted cb-btn-ghost hover:text-red-500"
                >
                  <X size={14} />
                </button>
              </div>
            );
          })}
        </div>
      )}
    </div>
  );

  return (
    <div className="fixed inset-0 z-50 flex justify-end bg-black/40 backdrop-blur-[1px]" onClick={onClose}>
      <aside
        className="flex h-full w-full max-w-sm flex-col border-l cb-border shadow-2xl"
        style={{ backgroundColor: 'var(--cb-background)' }}
        onClick={(e) => e.stopPropagation()}
      >
        <div className="flex items-center justify-between border-b cb-border px-4 py-3">
          <h2 className="text-base font-semibold">Tabs ({tabs.length})</h2>
          <button type="button" onClick={onClose} className="rounded-lg p-1.5 cb-btn-ghost">
            <X size={18} />
          </button>
        </div>
        <div className="flex-1 space-y-6 overflow-y-auto p-4">
          {renderGroup('Normal Tabs', normalTabs, false)}
          {renderGroup('Incognito Tabs', incognitoTabs, true)}
        </div>
      </aside>
    </div>
  );
};
