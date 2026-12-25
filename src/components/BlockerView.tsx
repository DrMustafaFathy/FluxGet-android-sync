import React, { useState } from 'react';
import { Plus, ShieldCheck, ShieldOff, Trash2 } from 'lucide-react';
import type { BlockerCategoryId, WebsiteBlockerCategory } from '../types';

interface BlockerViewProps {
  quiverGuardEnabled: boolean;
  onToggleQuiverGuard: () => void;
  categories: WebsiteBlockerCategory[];
  onToggleCategory: (id: BlockerCategoryId) => void;
  customBlockedDomains: string[];
  onAddCustomDomain: (domain: string) => void;
  onRemoveCustomDomain: (domain: string) => void;
}

export const BlockerView: React.FC<BlockerViewProps> = ({
  quiverGuardEnabled,
  onToggleQuiverGuard,
  categories,
  onToggleCategory,
  customBlockedDomains,
  onAddCustomDomain,
  onRemoveCustomDomain,
}) => {
  const [domainInput, setDomainInput] = useState('');

  const handleAdd = (e: React.FormEvent) => {
    e.preventDefault();
    const cleaned = domainInput
      .trim()
      .toLowerCase()
      .replace(/^https?:\/\//, '')
      .replace(/^www\./, '')
      .split('/')[0];
    if (!cleaned) return;
    onAddCustomDomain(cleaned);
    setDomainInput('');
  };

  return (
    <div className="h-full overflow-y-auto px-4 py-6 sm:px-8">
      <div className="mx-auto max-w-4xl space-y-6">
        <div>
          <h1 className="text-2xl font-bold tracking-tight">Quiver Guard &amp; Website Blocker</h1>
          <p className="text-sm cb-text-muted">
            Configure content filtering categories and custom blocked domains. Native Rust/C++ packet engines are replaced with in-browser navigation rules in this web edition.
          </p>
        </div>

        <div className="flex items-center justify-between gap-4 rounded-2xl cb-panel p-5">
          <div className="flex items-center gap-3">
            <div
              className="flex h-11 w-11 items-center justify-center rounded-2xl"
              style={{
                backgroundColor: quiverGuardEnabled
                  ? 'var(--cb-surface)'
                  : 'var(--cb-address-bar)',
                color: quiverGuardEnabled ? 'var(--cb-primary)' : 'var(--cb-text-muted)',
              }}
            >
              {quiverGuardEnabled ? <ShieldCheck size={22} /> : <ShieldOff size={22} />}
            </div>
            <div>
              <h2 className="text-base font-semibold">Quiver Guard</h2>
              <p className="text-xs cb-text-muted">
                Sandboxes embedded frames and applies privacy-first browsing defaults.
              </p>
            </div>
          </div>
          <button
            type="button"
            onClick={onToggleQuiverGuard}
            className={`rounded-xl px-4 py-2 text-xs font-semibold transition ${
              quiverGuardEnabled ? 'cb-btn-primary' : 'border cb-border cb-text-muted'
            }`}
          >
            {quiverGuardEnabled ? 'Enabled' : 'Disabled'}
          </button>
        </div>

        <section className="space-y-3">
          <h2 className="text-xs font-semibold uppercase tracking-wider cb-text-muted">
            Website Blocker Categories (HaGeZi)
          </h2>
          <div className="grid gap-3 sm:grid-cols-2">
            {categories.map((cat) => (
              <div
                key={cat.id}
                className="flex items-start justify-between gap-3 rounded-2xl cb-panel p-4"
              >
                <div className="min-w-0">
                  <div className="text-sm font-semibold">{cat.label}</div>
                  <p className="mt-0.5 text-xs cb-text-muted">{cat.desc}</p>
                  <p className="mt-1 truncate font-mono text-[10px] cb-text-muted">
                    {cat.downloadUrl}
                  </p>
                </div>
                <button
                  type="button"
                  onClick={() => onToggleCategory(cat.id)}
                  className={`shrink-0 rounded-xl px-3 py-1.5 text-xs font-semibold transition ${
                    cat.isEnabled ? 'cb-btn-primary' : 'border cb-border cb-text-muted'
                  }`}
                >
                  {cat.isEnabled ? 'On' : 'Off'}
                </button>
              </div>
            ))}
          </div>
        </section>

        <section className="space-y-3">
          <h2 className="text-xs font-semibold uppercase tracking-wider cb-text-muted">
            Custom Blocked Domains
          </h2>
          <form onSubmit={handleAdd} className="flex gap-2">
            <input
              type="text"
              placeholder="e.g. example.com"
              value={domainInput}
              onChange={(e) => setDomainInput(e.target.value)}
              className="flex-1 rounded-xl cb-input px-3 py-2 text-sm"
            />
            <button
              type="submit"
              className="inline-flex items-center gap-1.5 rounded-xl cb-btn-primary px-4 py-2 text-sm font-semibold"
            >
              <Plus size={15} />
              Block Domain
            </button>
          </form>

          {customBlockedDomains.length === 0 ? (
            <div className="rounded-2xl border border-dashed cb-border p-6 text-center text-xs cb-text-muted">
              No custom domains blocked yet. Try adding a domain to test the Website Blocked screen.
            </div>
          ) : (
            <div className="space-y-1.5">
              {customBlockedDomains.map((domain) => (
                <div
                  key={domain}
                  className="flex items-center justify-between rounded-xl cb-panel px-4 py-2.5"
                >
                  <span className="font-mono text-sm">{domain}</span>
                  <button
                    type="button"
                    onClick={() => onRemoveCustomDomain(domain)}
                    className="rounded-lg p-1.5 cb-text-muted hover:text-red-500"
                    title="Remove rule"
                  >
                    <Trash2 size={14} />
                  </button>
                </div>
              ))}
            </div>
          )}
        </section>
      </div>
    </div>
  );
};
