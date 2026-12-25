export type AppView =
  | 'browser'
  | 'bookmarks'
  | 'history'
  | 'downloads'
  | 'grabber'
  | 'blocker'
  | 'scripts'
  | 'settings';

export type BuiltInSearchEngineKey = 'duckduckgo' | 'brave' | 'ecosia' | 'google';

export interface SearchEngineDef {
  key: BuiltInSearchEngineKey;
  title: string;
  desc: string;
  homeUrl: string;
  queryPrefix: string;
}

export const BUILT_IN_SEARCH_ENGINES: SearchEngineDef[] = [
  {
    key: 'duckduckgo',
    title: 'DuckDuckGo',
    desc: 'Privacy-focused search without tracking',
    homeUrl: 'https://duckduckgo.com',
    queryPrefix: 'https://duckduckgo.com/?q=',
  },
  {
    key: 'brave',
    title: 'Brave Search',
    desc: 'Independent private search index',
    homeUrl: 'https://search.brave.com',
    queryPrefix: 'https://search.brave.com/search?q=',
  },
  {
    key: 'ecosia',
    title: 'Ecosia',
    desc: 'Search engine that plants trees',
    homeUrl: 'https://www.ecosia.org',
    queryPrefix: 'https://www.ecosia.org/search?q=',
  },
  {
    key: 'google',
    title: 'Google',
    desc: 'Broad web and image search',
    homeUrl: 'https://www.google.com',
    queryPrefix: 'https://www.google.com/search?q=',
  },
];

export interface BrowserProfile {
  id: string;
  name: string;
  color: string;
}

// Colors from ProfileRepository.palette
export const PROFILE_PALETTE = [
  '#1E88E5',
  '#E53935',
  '#43A047',
  '#FB8C00',
  '#8E24AA',
  '#00ACC1',
  '#D81B60',
  '#6D4C41',
];

export type TabRenderMode = 'iframe' | 'reader';

export interface BrowserTab {
  id: string;
  title: string;
  url: string;
  isIncognito: boolean;
  isPinned: boolean;
  profileId: string;
  history: string[];
  historyIndex: number;
  renderMode: TabRenderMode;
  lastActiveAt: number;
}

export interface HomeSiteTile {
  id: string;
  url: string;
  title: string;
}

export interface BookmarkFolder {
  id: string;
  name: string;
}

export interface BookmarkItem {
  id: string;
  url: string;
  title: string;
  addedAt: number;
  folderId: string | null;
}

export interface HistoryItem {
  id: string;
  url: string;
  title: string;
  visitedAt: number;
  profileId: string;
}

export type DownloadCategory =
  | 'Videos'
  | 'Images'
  | 'Audio'
  | 'Documents'
  | 'Archives'
  | 'Apps'
  | 'Others';

export type DownloadStatus = 'QUEUED' | 'DOWNLOADING' | 'PAUSED' | 'COMPLETE' | 'FAILED';

export interface DownloadItem {
  id: string;
  filename: string;
  url: string;
  category: DownloadCategory;
  status: DownloadStatus;
  sizeBytes: number | null;
  progress: number;
  createdAt: number;
  sourcePage?: string;
}

export type GrabberFileType =
  | 'video'
  | 'subtitle'
  | 'audio'
  | 'image'
  | 'document'
  | 'compressed'
  | 'program'
  | 'torrent'
  | 'other';

export interface GrabbedFile {
  url: string;
  filename: string;
  extension: string;
  type: GrabberFileType;
  sourcePage: string;
  sizeBytes: number | null;
}

export type BlockerCategoryId = 'gambling' | 'malware' | 'piracy' | 'porn' | 'scam' | 'social';

export interface WebsiteBlockerCategory {
  id: BlockerCategoryId;
  label: string;
  desc: string;
  downloadUrl: string;
  isEnabled: boolean;
  sampleDomains: string[];
}

export interface UserScriptItem {
  id: string;
  name: string;
  description: string;
  version: string;
  match: string[];
  grants: string[];
  enabled: boolean;
  code: string;
  updatedAt: number;
}
