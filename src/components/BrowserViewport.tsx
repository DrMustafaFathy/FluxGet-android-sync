import React, { useEffect, useState } from 'react';
import {
  AlertTriangle,
  BookOpen,
  ExternalLink,
  Globe,
  Loader2,
  Magnet,
  ShieldAlert,
} from 'lucide-react';
import type { BrowserTab, TabRenderMode } from '../types';
import { getDisplayHost } from '../utils/browser';

interface ReaderData {
  url: string;
  title: string;
  description: string;
  blocks: { kind: 'h1' | 'h2' | 'h3' | 'p' | 'li'; text: string }[];
  links: { text: string; url: string }[];
}

interface BrowserViewportProps {
  tab: BrowserTab;
  blockedInfo: { blocked: boolean; reason: string; domain: string };
  reloadToken: number;
  onChangeRenderMode: (mode: TabRenderMode) => void;
  onNavigate: (url: string) => void;
  onTitleUpdate: (title: string) => void;
  onOpenGrabber: (url: string) => void;
  onAllowDomainTemporarily: (domain: string) => void;
}

export const BrowserViewport: React.FC<BrowserViewportProps> = ({
  tab,
  blockedInfo,
  reloadToken,
  onChangeRenderMode,
  onNavigate,
  onTitleUpdate,
  onOpenGrabber,
  onAllowDomainTemporarily,
}) => {
  const [readerLoading, setReaderLoading] = useState(false);
  const [readerError, setReaderError] = useState<string | null>(null);
  const [readerData, setReaderData] = useState<ReaderData | null>(null);

  useEffect(() => {
    if (!tab.url || blockedInfo.blocked || tab.renderMode !== 'reader') return;
    let cancelled = false;
    setReaderLoading(true);
    setReaderError(null);
    fetch(`/api/reader?url=${encodeURIComponent(tab.url)}`)
      .then(async (res) => {
        const payload = await res.json();
        if (!res.ok) throw new Error(payload.error || 'Failed to load Reader View');
        return payload as ReaderData;
      })
      .then((data) => {
        if (cancelled) return;
        setReaderData(data);
        if (data.title) onTitleUpdate(data.title);
      })
      .catch((err) => {
        if (cancelled) return;
        setReaderError(err instanceof Error ? err.message : 'Unable to load page');
      })
      .finally(() => {
        if (!cancelled) setReaderLoading(false);
      });
    return () => {
      cancelled = true;
    };
  }, [tab.url, tab.renderMode, blockedInfo.blocked, reloadToken]);

  if (blockedInfo.blocked) {
    return (
      <div className="flex h-full items-center justify-center p-6">
        <div className="max-w-md rounded-3xl cb-panel p-8 text-center shadow-sm">
          <div
            className="mx-auto mb-4 flex h-14 w-14 items-center justify-center rounded-2xl"
            style={{ backgroundColor: 'rgba(176, 30, 48, 0.14)', color: 'var(--cb-danger)' }}
          >
            <ShieldAlert size={28} />
          </div>
          <h2 className="text-xl font-bold">Website Blocked</h2>
          <p className="mt-2 text-sm cb-text-muted">
            <span className="font-mono font-semibold">{blockedInfo.domain}</span> was blocked by{' '}
            <span className="font-medium">{blockedInfo.reason}</span>.
          </p>
          <div className="mt-6 flex flex-wrap justify-center gap-2">
            <button
              type="button"
              onClick={() => onNavigate('')}
              className="rounded-xl cb-btn-primary px-4 py-2 text-sm font-medium"
            >
              Return Home
            </button>
            <button
              type="button"
              onClick={() => onAllowDomainTemporarily(blockedInfo.domain)}
              className="rounded-xl border cb-border px-4 py-2 text-sm font-medium cb-btn-ghost"
            >
              Allow Once
            </button>
          </div>
        </div>
      </div>
    );
  }

  return (
    <div className="flex h-full flex-col">
      <div
        className="flex flex-wrap items-center justify-between gap-2 border-b cb-border px-4 py-1.5 text-xs"
        style={{ backgroundColor: 'var(--cb-card-subtle)' }}
      >
        <div className="flex items-center gap-2">
          <button
            type="button"
            onClick={() => onChangeRenderMode('reader')}
            className={`inline-flex items-center gap-1 rounded-lg px-2.5 py-1 font-medium transition ${
              tab.renderMode === 'reader' ? 'cb-btn-primary' : 'cb-btn-ghost cb-text-muted'
            }`}
          >
            <BookOpen size={13} />
            Reader View
          </button>
          <button
            type="button"
            onClick={() => onChangeRenderMode('iframe')}
            className={`inline-flex items-center gap-1 rounded-lg px-2.5 py-1 font-medium transition ${
              tab.renderMode === 'iframe' ? 'cb-btn-primary' : 'cb-btn-ghost cb-text-muted'
            }`}
          >
            <Globe size={13} />
            Web Embed
          </button>
          <span className="hidden cb-text-muted sm:inline">
            · {getDisplayHost(tab.url)}
          </span>
        </div>
        <div className="flex items-center gap-2">
          <button
            type="button"
            onClick={() => onOpenGrabber(tab.url)}
            className="inline-flex items-center gap-1 rounded-lg px-2 py-1 font-medium cb-btn-ghost transition"
          >
            <Magnet size={13} />
            Grab Files
          </button>
          <a
            href={tab.url}
            target="_blank"
            rel="noopener noreferrer"
            className="inline-flex items-center gap-1 rounded-lg px-2 py-1 font-medium cb-btn-ghost transition"
          >
            <ExternalLink size={13} />
            Open External
          </a>
        </div>
      </div>

      <div className="min-h-0 flex-1 overflow-y-auto">
        {tab.renderMode === 'iframe' ? (
          <div className="flex h-full flex-col">
            <iframe
              key={`${tab.id}-${tab.url}-${reloadToken}`}
              src={tab.url}
              title={tab.title || tab.url}
              className="h-full w-full flex-1 border-0 bg-white"
              sandbox="allow-scripts allow-same-origin allow-forms allow-popups"
            />
          </div>
        ) : (
          <div className="mx-auto max-w-3xl px-6 py-8">
            {readerLoading && (
              <div className="flex flex-col items-center justify-center gap-3 py-20 cb-text-muted">
                <Loader2 size={24} className="animate-spin" />
                <span className="text-sm">Extracting page content…</span>
              </div>
            )}
            {!readerLoading && readerError && (
              <div className="rounded-2xl cb-panel p-6">
                <div className="flex items-start gap-3">
                  <AlertTriangle size={20} style={{ color: 'var(--cb-warning)' }} className="mt-0.5 shrink-0" />
                  <div>
                    <h3 className="text-sm font-semibold">Couldn&apos;t fetch Reader View</h3>
                    <p className="mt-1 text-sm cb-text-muted">{readerError}</p>
                    <div className="mt-4 flex flex-wrap gap-2">
                      <button
                        type="button"
                        onClick={() => onChangeRenderMode('iframe')}
                        className="rounded-xl cb-btn-primary px-3.5 py-1.5 text-xs font-medium"
                      >
                        Try Web Embed
                      </button>
                      <a
                        href={tab.url}
                        target="_blank"
                        rel="noopener noreferrer"
                        className="rounded-xl border cb-border px-3.5 py-1.5 text-xs font-medium cb-btn-ghost"
                      >
                        Open in New Browser Tab
                      </a>
                    </div>
                  </div>
                </div>
              </div>
            )}
            {!readerLoading && !readerError && readerData && (
              <article className="space-y-4">
                <header className="border-b cb-border pb-4">
                  <p className="font-mono text-xs cb-text-muted break-all">{readerData.url}</p>
                  <h1 className="mt-2 text-2xl font-bold leading-tight sm:text-3xl">
                    {readerData.title}
                  </h1>
                  {readerData.description && (
                    <p className="mt-2 text-sm cb-text-muted">{readerData.description}</p>
                  )}
                </header>

                {readerData.blocks.length === 0 ? (
                  <p className="text-sm cb-text-muted">
                    No article text was extracted from this page. Try switching to{' '}
                    <button
                      type="button"
                      onClick={() => onChangeRenderMode('iframe')}
                      className="underline"
                    >
                      Web Embed
                    </button>{' '}
                    or opening it externally.
                  </p>
                ) : (
                  <div className="space-y-3 text-[15px] leading-relaxed">
                    {readerData.blocks.map((block, idx) => {
                      if (block.kind === 'h1') {
                        return (
                          <h2 key={idx} className="pt-3 text-xl font-bold">
                            {block.text}
                          </h2>
                        );
                      }
                      if (block.kind === 'h2') {
                        return (
                          <h2 key={idx} className="pt-3 text-lg font-semibold">
                            {block.text}
                          </h2>
                        );
                      }
                      if (block.kind === 'h3') {
                        return (
                          <h3 key={idx} className="pt-2 text-base font-semibold">
                            {block.text}
                          </h3>
                        );
                      }
                      if (block.kind === 'li') {
                        return (
                          <li key={idx} className="ml-5 list-disc">
                            {block.text}
                          </li>
                        );
                      }
                      return <p key={idx}>{block.text}</p>;
                    })}
                  </div>
                )}

                {readerData.links.length > 0 && (
                  <section className="mt-8 border-t cb-border pt-6">
                    <h2 className="mb-3 text-xs font-semibold uppercase tracking-wider cb-text-muted">
                      Links on this page
                    </h2>
                    <div className="grid gap-2 sm:grid-cols-2">
                      {readerData.links.map((link) => (
                        <button
                          key={link.url}
                          type="button"
                          onClick={() => onNavigate(link.url)}
                          className="truncate rounded-xl cb-panel px-3 py-2 text-left text-xs font-medium transition hover:opacity-85"
                        >
                          <div className="truncate">{link.text}</div>
                          <div className="truncate font-mono text-[11px] cb-text-muted">
                            {getDisplayHost(link.url)}
                          </div>
                        </button>
                      ))}
                    </div>
                  </section>
                )}
              </article>
            )}
          </div>
        )}
      </div>
    </div>
  );
};
