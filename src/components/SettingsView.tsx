import React, { useState } from 'react';
import { Moon, Plus, Sun, Trash2, User } from 'lucide-react';
import {
  ACCENT_PALETTES,
  SURFACE_INTENSITY_OPTIONS,
  type SurfaceIntensity,
  type ThemeMode,
} from '../theme/palettes';
import {
  BUILT_IN_SEARCH_ENGINES,
  PROFILE_PALETTE,
  type BrowserProfile,
  type BuiltInSearchEngineKey,
} from '../types';

interface SettingsViewProps {
  themeMode: ThemeMode;
  onChangeThemeMode: (mode: ThemeMode) => void;
  accentKey: string;
  onChangeAccentKey: (key: string) => void;
  surfaceIntensity: SurfaceIntensity;
  onChangeSurfaceIntensity: (intensity: SurfaceIntensity) => void;
  searchEngine: BuiltInSearchEngineKey;
  onChangeSearchEngine: (engine: BuiltInSearchEngineKey) => void;
  profiles: BrowserProfile[];
  activeProfileId: string;
  onSelectProfile: (id: string) => void;
  onCreateProfile: (name: string, color: string) => void;
  onDeleteProfile: (id: string) => void;
  onClearAllData: () => void;
}

export const SettingsView: React.FC<SettingsViewProps> = ({
  themeMode,
  onChangeThemeMode,
  accentKey,
  onChangeAccentKey,
  surfaceIntensity,
  onChangeSurfaceIntensity,
  searchEngine,
  onChangeSearchEngine,
  profiles,
  activeProfileId,
  onSelectProfile,
  onCreateProfile,
  onDeleteProfile,
  onClearAllData,
}) => {
  const [newProfileName, setNewProfileName] = useState('');
  const [newProfileColor, setNewProfileColor] = useState(PROFILE_PALETTE[0]);

  const handleAddProfile = (e: React.FormEvent) => {
    e.preventDefault();
    if (!newProfileName.trim()) return;
    onCreateProfile(newProfileName.trim(), newProfileColor);
    setNewProfileName('');
  };

  return (
    <div className="h-full overflow-y-auto px-4 py-6 sm:px-8">
      <div className="mx-auto max-w-4xl space-y-8">
        <div>
          <h1 className="text-2xl font-bold tracking-tight">Settings</h1>
          <p className="text-sm cb-text-muted">
            Theme studio, search engine, and browser profiles.
          </p>
        </div>

        <section className="space-y-4 rounded-2xl cb-panel p-5">
          <div className="flex flex-wrap items-center justify-between gap-3">
            <div>
              <h2 className="text-base font-semibold">Look &amp; Feel</h2>
              <p className="text-xs cb-text-muted">
                Ported from Clint Browser&apos;s Material 3 accent palettes and 5 surface intensities.
              </p>
            </div>
            <div className="inline-flex rounded-xl border cb-border p-1" style={{ backgroundColor: 'var(--cb-card-subtle)' }}>
              <button
                type="button"
                onClick={() => onChangeThemeMode('light')}
                className={`inline-flex items-center gap-1.5 rounded-lg px-3 py-1.5 text-xs font-medium ${
                  themeMode === 'light' ? 'cb-btn-primary' : 'cb-text-muted'
                }`}
              >
                <Sun size={13} />
                Light
              </button>
              <button
                type="button"
                onClick={() => onChangeThemeMode('dark')}
                className={`inline-flex items-center gap-1.5 rounded-lg px-3 py-1.5 text-xs font-medium ${
                  themeMode === 'dark' ? 'cb-btn-primary' : 'cb-text-muted'
                }`}
              >
                <Moon size={13} />
                Dark
              </button>
            </div>
          </div>

          <div>
            <h3 className="mb-2 text-xs font-semibold uppercase tracking-wider cb-text-muted">
              Accent Palette ({ACCENT_PALETTES.length})
            </h3>
            <div className="grid grid-cols-3 gap-2 sm:grid-cols-6">
              {ACCENT_PALETTES.map((palette) => {
                const swatch = themeMode === 'dark' ? palette.dark.primary : palette.light.primary;
                const active = accentKey === palette.key;
                return (
                  <button
                    key={palette.key}
                    type="button"
                    onClick={() => onChangeAccentKey(palette.key)}
                    className={`flex items-center gap-2 rounded-xl border px-2.5 py-2 text-left text-xs font-medium transition ${
                      active ? '' : 'cb-border cb-btn-ghost'
                    }`}
                    style={
                      active
                        ? { backgroundColor: 'var(--cb-surface)', borderColor: 'var(--cb-primary)' }
                        : undefined
                    }
                  >
                    <span
                      className="h-3.5 w-3.5 shrink-0 rounded-full border border-black/15"
                      style={{ backgroundColor: swatch }}
                    />
                    <span className="truncate">{palette.label}</span>
                  </button>
                );
              })}
            </div>
          </div>

          <div>
            <h3 className="mb-2 text-xs font-semibold uppercase tracking-wider cb-text-muted">
              Surface Intensity
            </h3>
            <div className="grid gap-2 sm:grid-cols-5">
              {SURFACE_INTENSITY_OPTIONS.map((opt) => {
                const active = surfaceIntensity === opt.key;
                return (
                  <button
                    key={opt.key}
                    type="button"
                    onClick={() => onChangeSurfaceIntensity(opt.key)}
                    className={`rounded-xl border px-3 py-2.5 text-left transition ${
                      active ? '' : 'cb-border cb-btn-ghost'
                    }`}
                    style={
                      active
                        ? { backgroundColor: 'var(--cb-surface)', borderColor: 'var(--cb-primary)' }
                        : undefined
                    }
                  >
                    <div className="text-xs font-semibold">{opt.label}</div>
                    <div className="mt-0.5 text-[11px] cb-text-muted">{opt.desc}</div>
                  </button>
                );
              })}
            </div>
          </div>
        </section>

        <section className="space-y-3 rounded-2xl cb-panel p-5">
          <h2 className="text-base font-semibold">Search Engine</h2>
          <div className="grid gap-2 sm:grid-cols-2">
            {BUILT_IN_SEARCH_ENGINES.map((engine) => {
              const active = searchEngine === engine.key;
              return (
                <button
                  key={engine.key}
                  type="button"
                  onClick={() => onChangeSearchEngine(engine.key)}
                  className={`rounded-xl border px-4 py-3 text-left transition ${
                    active ? '' : 'cb-border cb-btn-ghost'
                  }`}
                  style={
                    active
                      ? { backgroundColor: 'var(--cb-surface)', borderColor: 'var(--cb-primary)' }
                      : undefined
                  }
                >
                  <div className="text-sm font-semibold">{engine.title}</div>
                  <div className="text-xs cb-text-muted">{engine.desc}</div>
                </button>
              );
            })}
          </div>
        </section>

        <section className="space-y-4 rounded-2xl cb-panel p-5">
          <div>
            <h2 className="text-base font-semibold">Profiles</h2>
            <p className="text-xs cb-text-muted">Organize tabs under separate named browser profiles.</p>
          </div>
          <div className="space-y-2">
            {profiles.map((profile) => {
              const active = profile.id === activeProfileId;
              return (
                <div
                  key={profile.id}
                  className="flex items-center justify-between rounded-xl border px-3 py-2.5"
                  style={
                    active
                      ? { backgroundColor: 'var(--cb-surface)', borderColor: 'var(--cb-primary)' }
                      : { borderColor: 'var(--cb-border)' }
                  }
                >
                  <button
                    type="button"
                    onClick={() => onSelectProfile(profile.id)}
                    className="flex items-center gap-2.5 text-left"
                  >
                    <span
                      className="flex h-7 w-7 items-center justify-center rounded-full text-white"
                      style={{ backgroundColor: profile.color }}
                    >
                      <User size={14} />
                    </span>
                    <div>
                      <div className="text-sm font-semibold">{profile.name}</div>
                      <div className="text-[11px] cb-text-muted">
                        {active ? 'Active profile' : 'Click to switch'}
                      </div>
                    </div>
                  </button>
                  {profiles.length > 1 && (
                    <button
                      type="button"
                      onClick={() => onDeleteProfile(profile.id)}
                      className="rounded-lg p-1.5 cb-text-muted hover:text-red-500"
                    >
                      <Trash2 size={14} />
                    </button>
                  )}
                </div>
              );
            })}
          </div>
          <form onSubmit={handleAddProfile} className="flex flex-wrap items-center gap-2">
            <input
              type="text"
              placeholder="New profile name"
              value={newProfileName}
              onChange={(e) => setNewProfileName(e.target.value)}
              className="flex-1 min-w-[160px] rounded-xl cb-input px-3 py-2 text-sm"
            />
            <div className="flex items-center gap-1">
              {PROFILE_PALETTE.map((c) => (
                <button
                  key={c}
                  type="button"
                  onClick={() => setNewProfileColor(c)}
                  className={`h-6 w-6 rounded-full border-2 ${
                    newProfileColor === c ? 'border-current scale-110' : 'border-transparent'
                  }`}
                  style={{ backgroundColor: c }}
                  aria-label={`Color ${c}`}
                />
              ))}
            </div>
            <button
              type="submit"
              className="inline-flex items-center gap-1 rounded-xl cb-btn-primary px-3.5 py-2 text-xs font-semibold"
            >
              <Plus size={14} />
              Add Profile
            </button>
          </form>
        </section>

        <section className="flex flex-wrap items-center justify-between gap-3 rounded-2xl cb-panel p-5">
          <div>
            <h2 className="text-base font-semibold">Privacy &amp; Data</h2>
            <p className="text-xs cb-text-muted">
              All data is stored locally in your browser&apos;s localStorage. Zero telemetry.
            </p>
          </div>
          <button
            type="button"
            onClick={onClearAllData}
            className="rounded-xl border border-red-400/50 px-4 py-2 text-xs font-semibold text-red-500 hover:bg-red-500/10"
          >
            Reset Browsing Data
          </button>
        </section>
      </div>
    </div>
  );
};
