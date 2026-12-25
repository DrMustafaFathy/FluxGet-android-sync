import {
  BUILT_IN_SEARCH_ENGINES,
  type BuiltInSearchEngineKey,
  type DownloadCategory,
  type GrabberFileType,
  type WebsiteBlockerCategory,
} from '../types';

const SUBTITLE_EXT = new Set(['srt', 'vtt', 'ass', 'sub', 'ssa', 'sbv', 'smi']);
const VIDEO_EXT = new Set([
  'mp4', 'mkv', 'webm', 'avi', 'mov', 'wmv', 'flv', 'm4v', '3gp', 'mpg', 'mpeg', 'ts', 'ogv', 'm3u8',
]);
const AUDIO_EXT = new Set([
  'mp3', 'm4a', 'aac', 'wav', 'flac', 'ogg', 'wma', 'opus', 'mid', 'midi', 'aiff', 'alac',
]);
const IMAGE_EXT = new Set([
  'jpg', 'jpeg', 'png', 'gif', 'webp', 'bmp', 'heic', 'heif', 'svg', 'tiff', 'tif', 'ico', 'avif',
]);
const DOCUMENT_EXT = new Set([
  'pdf', 'doc', 'docx', 'xls', 'xlsx', 'ppt', 'pptx', 'txt', 'rtf', 'odt', 'csv', 'epub', 'md', 'json', 'xml',
]);
const ARCHIVE_EXT = new Set([
  'zip', 'rar', '7z', 'tar', 'gz', 'bz2', 'xz', 'iso', 'zst', 'tgz',
]);
const APP_EXT = new Set(['apk', 'apks', 'xapk', 'exe', 'msi', 'dmg', 'deb', 'rpm', 'appimage']);

export function getExtensionFromUrl(url: string): string {
  try {
    const pathname = new URL(url).pathname;
    const lastSegment = pathname.split('/').pop() || '';
    const dot = lastSegment.lastIndexOf('.');
    if (dot === -1 || dot === lastSegment.length - 1) return '';
    return lastSegment.slice(dot + 1).toLowerCase();
  } catch {
    return '';
  }
}

export function getFilenameFromUrl(url: string): string {
  try {
    const parsed = new URL(url);
    const segment = decodeURIComponent(parsed.pathname.split('/').filter(Boolean).pop() || '');
    return segment || parsed.hostname;
  } catch {
    return 'download';
  }
}

export function classifyDownloadCategory(url: string): DownloadCategory {
  const ext = getExtensionFromUrl(url);
  if (VIDEO_EXT.has(ext) || SUBTITLE_EXT.has(ext)) return 'Videos';
  if (IMAGE_EXT.has(ext)) return 'Images';
  if (AUDIO_EXT.has(ext)) return 'Audio';
  if (DOCUMENT_EXT.has(ext)) return 'Documents';
  if (ARCHIVE_EXT.has(ext)) return 'Archives';
  if (APP_EXT.has(ext)) return 'Apps';
  return 'Others';
}

export function classifyGrabberType(ext: string): GrabberFileType {
  const clean = ext.toLowerCase();
  if (SUBTITLE_EXT.has(clean)) return 'subtitle';
  if (VIDEO_EXT.has(clean)) return 'video';
  if (AUDIO_EXT.has(clean)) return 'audio';
  if (IMAGE_EXT.has(clean)) return 'image';
  if (DOCUMENT_EXT.has(clean)) return 'document';
  if (ARCHIVE_EXT.has(clean)) return 'compressed';
  if (APP_EXT.has(clean)) return 'program';
  if (clean === 'torrent') return 'torrent';
  return 'other';
}

export function resolveNavigationInput(
  rawInput: string,
  searchEngineKey: BuiltInSearchEngineKey,
): string {
  const input = rawInput.trim();
  if (!input) return '';

  if (/^https?:\/\//i.test(input)) {
    return input;
  }

  const looksLikeHost =
    !/\s/.test(input) &&
    (/^[a-z0-9-]+(\.[a-z0-9-]+)+([/:?#].*)?$/i.test(input) || /^localhost(:\d+)?([/?#].*)?$/i.test(input));

  if (looksLikeHost) {
    return `https://${input}`;
  }

  const engine =
    BUILT_IN_SEARCH_ENGINES.find((e) => e.key === searchEngineKey) ?? BUILT_IN_SEARCH_ENGINES[0];
  return engine.queryPrefix + encodeURIComponent(input);
}

export function getDisplayHost(url: string): string {
  if (!url) return 'Home';
  try {
    return new URL(url).hostname.replace(/^www\./, '');
  } catch {
    return url;
  }
}

export function formatBytes(bytes: number | null): string {
  if (bytes === null || !Number.isFinite(bytes) || bytes < 0) return 'Unknown';
  if (bytes < 1024) return `${bytes} B`;
  const units = ['KB', 'MB', 'GB', 'TB'];
  let val = bytes / 1024;
  let i = 0;
  while (val >= 1024 && i < units.length - 1) {
    val /= 1024;
    i++;
  }
  return `${val.toFixed(val >= 10 ? 0 : 1)} ${units[i]}`;
}

export function formatRelativeTime(timestamp: number): string {
  const diff = Date.now() - timestamp;
  const sec = Math.floor(diff / 1000);
  if (sec < 60) return 'Just now';
  const min = Math.floor(sec / 60);
  if (min < 60) return `${min}m ago`;
  const hrs = Math.floor(min / 60);
  if (hrs < 24) return `${hrs}h ago`;
  const days = Math.floor(hrs / 24);
  if (days < 7) return `${days}d ago`;
  return new Date(timestamp).toLocaleDateString();
}

export function checkBlockedUrl(
  url: string,
  categories: WebsiteBlockerCategory[],
  customBlockedDomains: string[],
): { blocked: boolean; reason: string; domain: string } {
  if (!url) return { blocked: false, reason: '', domain: '' };
  let host = '';
  try {
    host = new URL(url).hostname.toLowerCase().replace(/^www\./, '');
  } catch {
    return { blocked: false, reason: '', domain: '' };
  }

  for (const raw of customBlockedDomains) {
    const pattern = raw.trim().toLowerCase().replace(/^https?:\/\//, '').replace(/^www\./, '').split('/')[0];
    if (!pattern) continue;
    if (host === pattern || host.endsWith(`.${pattern}`)) {
      return { blocked: true, reason: `Custom rule (${pattern})`, domain: host };
    }
  }

  for (const cat of categories) {
    if (!cat.isEnabled) continue;
    for (const d of cat.sampleDomains) {
      if (host === d || host.endsWith(`.${d}`)) {
        return { blocked: true, reason: `Website Blocker · ${cat.label}`, domain: host };
      }
    }
  }

  return { blocked: false, reason: '', domain: host };
}

export function parseUserScriptMetadata(code: string): {
  name: string;
  description: string;
  version: string;
  match: string[];
  grants: string[];
} {
  const metaMatch = code.match(/\/\/\s*==UserScript==([\s\S]*?)\/\/\s*==\/UserScript==/);
  const block = metaMatch ? metaMatch[1] : '';
  const readSingle = (key: string, fallback: string) => {
    const m = block.match(new RegExp(`//\\s*@${key}\\s+(.+)`));
    return m ? m[1].trim() : fallback;
  };
  const readMany = (key: string) => {
    const matches = [...block.matchAll(new RegExp(`//\\s*@${key}\\s+(.+)`, 'g'))];
    return matches.map((m) => m[1].trim());
  };
  return {
    name: readSingle('name', 'Untitled Script'),
    description: readSingle('description', ''),
    version: readSingle('version', '1.0.0'),
    match: readMany('match'),
    grants: readMany('grant'),
  };
}

export function createId(): string {
  return `${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 9)}`;
}

export function exportBookmarksToHtml(
  bookmarks: { title: string; url: string; addedAt: number }[],
): string {
  const escape = (s: string) =>
    s.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;');
  const items = bookmarks
    .map(
      (b) =>
        `    <DT><A HREF="${escape(b.url)}" ADD_DATE="${Math.floor(b.addedAt / 1000)}">${escape(b.title)}</A>`,
    )
    .join('\n');
  return `<!DOCTYPE NETSCAPE-Bookmark-file-1>
<META HTTP-EQUIV="Content-Type" CONTENT="text/html; charset=UTF-8">
<TITLE>Clint Browser Bookmarks</TITLE>
<H1>Bookmarks</H1>
<DL><p>
${items}
</DL><p>
`;
}
