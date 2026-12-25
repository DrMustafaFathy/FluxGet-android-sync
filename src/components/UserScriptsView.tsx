import React, { useState } from 'react';
import { FileCode2, Plus, Save, Trash2 } from 'lucide-react';
import type { UserScriptItem } from '../types';
import { parseUserScriptMetadata } from '../utils/browser';

interface UserScriptsViewProps {
  scripts: UserScriptItem[];
  onSaveScript: (script: Omit<UserScriptItem, 'id' | 'updatedAt'>, existingId?: string) => void;
  onToggleScript: (id: string) => void;
  onDeleteScript: (id: string) => void;
}

const SCRIPT_TEMPLATE = `// ==UserScript==
// @name         New Script
// @description  Custom helper script
// @version      1.0.0
// @match        *://*/*
// @grant        GM.getValue
// ==/UserScript==

(function() {
  // Your script code here
})();`;

export const UserScriptsView: React.FC<UserScriptsViewProps> = ({
  scripts,
  onSaveScript,
  onToggleScript,
  onDeleteScript,
}) => {
  const [editingId, setEditingId] = useState<string | null>(null);
  const [code, setCode] = useState<string>(SCRIPT_TEMPLATE);
  const [editorOpen, setEditorOpen] = useState(false);

  const openNew = () => {
    setEditingId(null);
    setCode(SCRIPT_TEMPLATE);
    setEditorOpen(true);
  };

  const openEdit = (script: UserScriptItem) => {
    setEditingId(script.id);
    setCode(script.code);
    setEditorOpen(true);
  };

  const handleSave = () => {
    const meta = parseUserScriptMetadata(code);
    const existing = scripts.find((s) => s.id === editingId);
    onSaveScript(
      {
        name: meta.name,
        description: meta.description,
        version: meta.version,
        match: meta.match.length ? meta.match : ['*://*/*'],
        grants: meta.grants,
        enabled: existing ? existing.enabled : true,
        code,
      },
      editingId ?? undefined,
    );
    setEditorOpen(false);
  };

  return (
    <div className="h-full overflow-y-auto px-4 py-6 sm:px-8">
      <div className="mx-auto max-w-4xl space-y-6">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div>
            <h1 className="text-2xl font-bold tracking-tight">User Scripts</h1>
            <p className="text-sm cb-text-muted">
              Manage Tampermonkey-style metadata headers (@match, @grant, @version) and script code.
            </p>
          </div>
          <button
            type="button"
            onClick={openNew}
            className="inline-flex items-center gap-1.5 rounded-xl cb-btn-primary px-3.5 py-2 text-xs font-semibold"
          >
            <Plus size={14} />
            New Script
          </button>
        </div>

        {editorOpen && (
          <div className="space-y-3 rounded-2xl cb-panel p-4">
            <div className="flex items-center justify-between">
              <span className="text-sm font-semibold">
                {editingId ? 'Edit User Script' : 'Create User Script'}
              </span>
              <div className="flex gap-2">
                <button
                  type="button"
                  onClick={() => setEditorOpen(false)}
                  className="rounded-xl border cb-border px-3 py-1.5 text-xs font-medium cb-btn-ghost"
                >
                  Cancel
                </button>
                <button
                  type="button"
                  onClick={handleSave}
                  className="inline-flex items-center gap-1 rounded-xl cb-btn-primary px-3 py-1.5 text-xs font-semibold"
                >
                  <Save size={13} />
                  Save Script
                </button>
              </div>
            </div>
            <textarea
              value={code}
              onChange={(e) => setCode(e.target.value)}
              rows={12}
              spellCheck={false}
              className="w-full rounded-xl cb-input p-3 font-mono text-xs leading-relaxed"
            />
          </div>
        )}

        <div className="space-y-2.5">
          {scripts.length === 0 ? (
            <div className="rounded-2xl border border-dashed cb-border p-10 text-center text-sm cb-text-muted">
              No user scripts saved yet.
            </div>
          ) : (
            scripts.map((script) => (
              <div key={script.id} className="rounded-2xl cb-panel p-4">
                <div className="flex items-start justify-between gap-3">
                  <div className="flex items-start gap-3 min-w-0">
                    <div
                      className="flex h-10 w-10 shrink-0 items-center justify-center rounded-xl"
                      style={{ backgroundColor: 'var(--cb-surface)', color: 'var(--cb-primary)' }}
                    >
                      <FileCode2 size={18} />
                    </div>
                    <div className="min-w-0">
                      <div className="flex flex-wrap items-center gap-2">
                        <span className="text-sm font-semibold">{script.name}</span>
                        <span className="font-mono text-[11px] cb-text-muted">v{script.version}</span>
                      </div>
                      {script.description && (
                        <p className="mt-0.5 text-xs cb-text-muted">{script.description}</p>
                      )}
                      <div className="mt-1.5 font-mono text-[11px] cb-text-muted">
                        @match: {script.match.join(', ')}
                      </div>
                    </div>
                  </div>
                  <div className="flex shrink-0 items-center gap-1.5">
                    <button
                      type="button"
                      onClick={() => openEdit(script)}
                      className="rounded-xl border cb-border px-2.5 py-1 text-xs font-medium cb-btn-ghost"
                    >
                      Edit
                    </button>
                    <button
                      type="button"
                      onClick={() => onToggleScript(script.id)}
                      className={`rounded-xl px-2.5 py-1 text-xs font-semibold ${
                        script.enabled ? 'cb-btn-primary' : 'border cb-border cb-text-muted'
                      }`}
                    >
                      {script.enabled ? 'On' : 'Off'}
                    </button>
                    <button
                      type="button"
                      onClick={() => onDeleteScript(script.id)}
                      className="rounded-lg p-1.5 cb-text-muted hover:text-red-500"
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
