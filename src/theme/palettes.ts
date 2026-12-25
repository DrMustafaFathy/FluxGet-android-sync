export interface ThemeSurfaces {
  primary: string;
  surface: string;
  background: string;
  addressBar: string;
}

export interface AccentPaletteDef {
  key: string;
  label: string;
  light: ThemeSurfaces;
  dark: ThemeSurfaces;
}

export type ThemeMode = 'light' | 'dark';

export type SurfaceIntensity =
  | 'no_tint'
  | 'soft_tint'
  | 'strong_tint'
  | 'pure_mode'
  | 'amoled_no_tint';

export const SURFACE_INTENSITY_OPTIONS: { key: SurfaceIntensity; label: string; desc: string }[] = [
  { key: 'no_tint', label: 'No Tint', desc: 'Neutral surfaces with accent controls' },
  { key: 'soft_tint', label: 'Soft Tint', desc: 'Balanced Material 3 tinted surfaces' },
  { key: 'strong_tint', label: 'Strong Tint', desc: 'Rich accent-colored surfaces' },
  { key: 'pure_mode', label: 'Pure Mode', desc: 'High-contrast pure white or deep black' },
  { key: 'amoled_no_tint', label: 'AMOLED', desc: 'True black background for dark mode' },
];

// Extracted directly from Clint Browser app/src/main/java/com/jhaiian/clint/ui/theme/AccentPalettes.kt
export const ACCENT_PALETTES: AccentPaletteDef[] = [
  {
    key: 'default',
    label: 'Default',
    light: { primary: '#1A1A1A', surface: '#FFFFFF', background: '#FAFAFA', addressBar: '#F0F0F0' },
    dark: { primary: '#E0E0E0', surface: '#1E1E1E', background: '#121212', addressBar: '#2C2C2C' },
  },
  {
    key: 'purple',
    label: 'Purple',
    light: { primary: '#7053B5', surface: '#EBE3FA', background: '#F3EEFF', addressBar: '#E2D7F5' },
    dark: { primary: '#9B7EDB', surface: '#241E3E', background: '#1A1530', addressBar: '#302952' },
  },
  {
    key: 'deep_purple',
    label: 'Deep Purple',
    light: { primary: '#5B3DB0', surface: '#E2D9F5', background: '#EFEAFA', addressBar: '#D3C5EF' },
    dark: { primary: '#8A6FD9', surface: '#1C1530', background: '#130E22', addressBar: '#261C42' },
  },
  {
    key: 'royal_purple',
    label: 'Royal Purple',
    light: { primary: '#6B1FC7', surface: '#E9DBF9', background: '#F3EBFC', addressBar: '#DCC7F5' },
    dark: { primary: '#A374E8', surface: '#241640', background: '#190F2A', addressBar: '#302054' },
  },
  {
    key: 'lavender',
    label: 'Lavender',
    light: { primary: '#9B72C4', surface: '#F2E7F8', background: '#F9F2FC', addressBar: '#E9D9F2' },
    dark: { primary: '#C8A2E0', surface: '#2B2436', background: '#1F1A28', addressBar: '#382F48' },
  },
  {
    key: 'indigo',
    label: 'Indigo',
    light: { primary: '#5361B5', surface: '#E3E6FA', background: '#EEF0FF', addressBar: '#D7DCF5' },
    dark: { primary: '#7E8FDB', surface: '#1E223E', background: '#151830', addressBar: '#292E52' },
  },
  {
    key: 'blue',
    label: 'Blue',
    light: { primary: '#1B58B0', surface: '#E2EDFB', background: '#EEF4FF', addressBar: '#D5E5F7' },
    dark: { primary: '#79ADEF', surface: '#162030', background: '#0F1829', addressBar: '#1E2B40' },
  },
  {
    key: 'azure',
    label: 'Azure',
    light: { primary: '#1D6FBE', surface: '#DAEAF9', background: '#EAF3FC', addressBar: '#C6DEF5' },
    dark: { primary: '#5AA8F0', surface: '#12212F', background: '#0B1520', addressBar: '#1A2D3E' },
  },
  {
    key: 'cyan',
    label: 'Cyan',
    light: { primary: '#1D82AC', surface: '#DBF2FA', background: '#E8F9FF', addressBar: '#CCE9F5' },
    dark: { primary: '#6FCFEF', surface: '#162E36', background: '#0E1E24', addressBar: '#1D3C46' },
  },
  {
    key: 'teal',
    label: 'Teal',
    light: { primary: '#1E8C86', surface: '#DFF5F2', background: '#EAFBF9', addressBar: '#D0EDE9' },
    dark: { primary: '#5EC6C0', surface: '#16302E', background: '#0F1F1E', addressBar: '#1D3E3B' },
  },
  {
    key: 'emerald',
    label: 'Emerald',
    light: { primary: '#138A5E', surface: '#D3F5E4', background: '#E5FBF1', addressBar: '#BFEBD3' },
    dark: { primary: '#3FCA8B', surface: '#132E22', background: '#0C1F17', addressBar: '#1A3D2C' },
  },
  {
    key: 'mint',
    label: 'Mint',
    light: { primary: '#1E9C5E', surface: '#DBFAE9', background: '#E8FFF3', addressBar: '#CCF2DB' },
    dark: { primary: '#6FDBA8', surface: '#173627', background: '#0F241A', addressBar: '#1E4634' },
  },
  {
    key: 'green',
    label: 'Green',
    light: { primary: '#1A6B3A', surface: '#DCEEE4', background: '#EDFAF2', addressBar: '#CAE4D5' },
    dark: { primary: '#6BD490', surface: '#0F2216', background: '#0A1A0F', addressBar: '#152D1E' },
  },
  {
    key: 'gold',
    label: 'Gold',
    light: { primary: '#9A7815', surface: '#F7ECC8', background: '#FDF8E9', addressBar: '#EFDFA9' },
    dark: { primary: '#D4AF37', surface: '#332912', background: '#231C0D', addressBar: '#423518' },
  },
  {
    key: 'amber',
    label: 'Amber',
    light: { primary: '#B5821E', surface: '#FAEDD3', background: '#FFF6E6', addressBar: '#F5E3BE' },
    dark: { primary: '#E0AC5E', surface: '#362A16', background: '#261C0F', addressBar: '#46371D' },
  },
  {
    key: 'orange',
    label: 'Orange',
    light: { primary: '#B85200', surface: '#FFE8CC', background: '#FFF4E8', addressBar: '#FFD9AA' },
    dark: { primary: '#FFAD66', surface: '#231200', background: '#1A0D00', addressBar: '#2E1A00' },
  },
  {
    key: 'coral',
    label: 'Coral',
    light: { primary: '#B5501E', surface: '#FAE4D9', background: '#FFF1EA', addressBar: '#F5D6C6' },
    dark: { primary: '#E08A6F', surface: '#362017', background: '#261510', addressBar: '#46291D' },
  },
  {
    key: 'crimson',
    label: 'Crimson',
    light: { primary: '#B01E30', surface: '#FADBDD', background: '#FFEBEC', addressBar: '#F5CCCE' },
    dark: { primary: '#DB6F7E', surface: '#361717', background: '#24100F', addressBar: '#461D1D' },
  },
  {
    key: 'ruby',
    label: 'Ruby',
    light: { primary: '#C3123A', surface: '#FBD6DC', background: '#FFEBEE', addressBar: '#F5C1C9' },
    dark: { primary: '#E5566B', surface: '#351319', background: '#220C10', addressBar: '#481A22' },
  },
  {
    key: 'pink',
    label: 'Pink',
    light: { primary: '#B5527F', surface: '#FAE3ED', background: '#FFF0F6', addressBar: '#F5D7E5' },
    dark: { primary: '#E091B0', surface: '#3A1E2B', background: '#2A151E', addressBar: '#4A2738' },
  },
  {
    key: 'slate',
    label: 'Slate',
    light: { primary: '#5C6875', surface: '#E7E9EC', background: '#F2F3F5', addressBar: '#DCDFE3' },
    dark: { primary: '#9AA5B1', surface: '#212428', background: '#16181B', addressBar: '#2A2E33' },
  },
  {
    key: 'graphite',
    label: 'Graphite',
    light: { primary: '#5E5E5E', surface: '#E8E8E8', background: '#F2F2F2', addressBar: '#DCDCDC' },
    dark: { primary: '#9B9B9B', surface: '#1F1F1F', background: '#141414', addressBar: '#292929' },
  },
  {
    key: 'obsidian',
    label: 'Obsidian',
    light: { primary: '#4E5661', surface: '#E4E6E8', background: '#F0F1F2', addressBar: '#D6D9DC' },
    dark: { primary: '#8A93A0', surface: '#121417', background: '#0A0B0D', addressBar: '#1A1D21' },
  },
  {
    key: 'onyx',
    label: 'Onyx',
    light: { primary: '#615A52', surface: '#E8E6E3', background: '#F3F2F0', addressBar: '#DBD8D4' },
    dark: { primary: '#A39B93', surface: '#171614', background: '#0D0C0B', addressBar: '#201F1C' },
  },
];

function hexToRgb(hex: string): [number, number, number] {
  const clean = hex.replace('#', '');
  return [
    parseInt(clean.slice(0, 2), 16),
    parseInt(clean.slice(2, 4), 16),
    parseInt(clean.slice(4, 6), 16),
  ];
}

function mixHex(a: string, b: string, weightB: number): string {
  const [r1, g1, b1] = hexToRgb(a);
  const [r2, g2, b2] = hexToRgb(b);
  const r = Math.round(r1 * (1 - weightB) + r2 * weightB);
  const g = Math.round(g1 * (1 - weightB) + g2 * weightB);
  const bl = Math.round(b1 * (1 - weightB) + b2 * weightB);
  return `#${r.toString(16).padStart(2, '0')}${g.toString(16).padStart(2, '0')}${bl.toString(16).padStart(2, '0')}`;
}

function contrastText(hex: string): string {
  const [r, g, b] = hexToRgb(hex);
  const lum = (0.299 * r + 0.587 * g + 0.114 * b) / 255;
  return lum > 0.58 ? '#121212' : '#FFFFFF';
}

export function applyClintTheme(accentKey: string, mode: ThemeMode, intensity: SurfaceIntensity) {
  const palette = ACCENT_PALETTES.find((p) => p.key === accentKey) ?? ACCENT_PALETTES[1];
  const base = mode === 'dark' ? palette.dark : palette.light;
  const isDark = mode === 'dark';

  let surface = base.surface;
  let background = base.background;
  let addressBar = base.addressBar;
  let card = isDark ? mixHex(base.surface, '#FFFFFF', 0.04) : '#FFFFFF';
  let cardSubtle = isDark ? mixHex(base.surface, '#000000', 0.15) : mixHex(base.surface, '#FFFFFF', 0.5);

  if (intensity === 'no_tint') {
    background = isDark ? '#121212' : '#FAFAFA';
    surface = isDark ? '#1D1D1D' : '#F3F3F3';
    addressBar = isDark ? '#2A2A2A' : '#ECECEC';
    card = isDark ? '#1B1B1B' : '#FFFFFF';
    cardSubtle = isDark ? '#222222' : '#F5F5F5';
  } else if (intensity === 'soft_tint') {
    background = isDark ? mixHex('#121212', base.primary, 0.08) : mixHex('#FFFFFF', base.surface, 0.45);
    surface = isDark ? mixHex('#191919', base.primary, 0.12) : mixHex('#FFFFFF', base.surface, 0.72);
    addressBar = isDark ? mixHex('#242424', base.primary, 0.16) : mixHex('#F0F0F0', base.addressBar, 0.55);
    card = isDark ? mixHex('#1A1A1A', base.primary, 0.09) : '#FFFFFF';
    cardSubtle = isDark ? mixHex('#202020', base.primary, 0.12) : mixHex('#FFFFFF', base.surface, 0.35);
  } else if (intensity === 'pure_mode') {
    background = isDark ? '#000000' : '#FFFFFF';
    surface = isDark ? '#0B0B0B' : '#F7F7F7';
    addressBar = isDark ? '#171717' : '#EFEFEF';
    card = isDark ? '#0E0E0E' : '#FFFFFF';
    cardSubtle = isDark ? '#151515' : '#F6F6F6';
  } else if (intensity === 'amoled_no_tint') {
    background = isDark ? '#000000' : '#FAFAFA';
    surface = isDark ? '#090909' : '#F2F2F2';
    addressBar = isDark ? '#161616' : '#EAEAEA';
    card = isDark ? '#0C0C0C' : '#FFFFFF';
    cardSubtle = isDark ? '#141414' : '#F4F4F4';
  }

  const root = document.documentElement;
  root.style.setProperty('--cb-primary', base.primary);
  root.style.setProperty('--cb-primary-fg', contrastText(base.primary));
  root.style.setProperty('--cb-surface', surface);
  root.style.setProperty('--cb-background', background);
  root.style.setProperty('--cb-address-bar', addressBar);
  root.style.setProperty('--cb-card', card);
  root.style.setProperty('--cb-card-subtle', cardSubtle);
  root.style.setProperty('--cb-text', isDark ? '#F2F0F5' : '#18141F');
  root.style.setProperty('--cb-text-muted', isDark ? '#A69FB5' : '#5C546B');
  root.style.setProperty(
    '--cb-border',
    isDark ? 'rgba(255, 255, 255, 0.12)' : 'rgba(24, 20, 31, 0.12)',
  );
  root.style.colorScheme = mode;
}
