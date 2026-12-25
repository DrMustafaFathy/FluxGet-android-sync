import {
  type BookmarkFolder,
  type BookmarkItem,
  type BrowserProfile,
  type HomeSiteTile,
  PROFILE_PALETTE,
  type UserScriptItem,
  type WebsiteBlockerCategory,
} from '../types';

export const DEFAULT_PROFILES: BrowserProfile[] = [
  { id: 'default', name: 'Personal', color: PROFILE_PALETTE[4] },
  { id: 'work', name: 'Work', color: PROFILE_PALETTE[0] },
];

export const DEFAULT_HOME_TILES: HomeSiteTile[] = [
  { id: 'tile-wikipedia', title: 'Wikipedia', url: 'https://www.wikipedia.org' },
  { id: 'tile-github', title: 'GitHub', url: 'https://github.com/jhaiian/ClintBrowser' },
  { id: 'tile-ddg', title: 'DuckDuckGo', url: 'https://duckduckgo.com' },
  { id: 'tile-mdn', title: 'MDN Docs', url: 'https://developer.mozilla.org' },
  { id: 'tile-archive', title: 'Archive.org', url: 'https://archive.org' },
  { id: 'tile-hn', title: 'Hacker News', url: 'https://news.ycombinator.com' },
];

export const DEFAULT_BOOKMARK_FOLDERS: BookmarkFolder[] = [
  { id: 'folder-reading', name: 'Reading' },
  { id: 'folder-dev', name: 'Developer' },
];

export const DEFAULT_BOOKMARKS: BookmarkItem[] = [
  {
    id: 'bm-1',
    title: 'Clint Browser on GitHub',
    url: 'https://github.com/jhaiian/ClintBrowser',
    addedAt: Date.now() - 86400000 * 3,
    folderId: 'folder-dev',
  },
  {
    id: 'bm-2',
    title: 'Wikipedia',
    url: 'https://www.wikipedia.org',
    addedAt: Date.now() - 86400000 * 2,
    folderId: 'folder-reading',
  },
  {
    id: 'bm-3',
    title: 'MDN Web Docs',
    url: 'https://developer.mozilla.org',
    addedAt: Date.now() - 86400000,
    folderId: 'folder-dev',
  },
];

// Directly matching WebsiteBlockerDefaults.CATEGORIES in WebsiteBlockerCategory.kt
const HAGEZI_SOURCE = 'https://raw.githubusercontent.com/hagezi/dns-blocklists/main/wildcard';

export const DEFAULT_BLOCKER_CATEGORIES: WebsiteBlockerCategory[] = [
  {
    id: 'gambling',
    label: 'Gambling',
    desc: 'Blocks betting, casino, and wagering sites',
    downloadUrl: `${HAGEZI_SOURCE}/gambling-onlydomains.txt`,
    isEnabled: false,
    sampleDomains: ['bet365.com', 'draftkings.com', 'pokerstars.com', 'stake.com'],
  },
  {
    id: 'malware',
    label: 'Malware & Threat Feeds',
    desc: 'Blocks known malware, phishing, and cryptojacking hosts',
    downloadUrl: `${HAGEZI_SOURCE}/tif-onlydomains.txt`,
    isEnabled: true,
    sampleDomains: ['malware-test.invalid', 'phishing-example.invalid'],
  },
  {
    id: 'piracy',
    label: 'Piracy',
    desc: 'Blocks warez, illegal streaming, and piracy indexes',
    downloadUrl: `${HAGEZI_SOURCE}/anti.piracy-onlydomains.txt`,
    isEnabled: false,
    sampleDomains: ['pirate-test.invalid'],
  },
  {
    id: 'porn',
    label: 'Adult / NSFW',
    desc: 'Blocks adult and explicit content domains',
    downloadUrl: `${HAGEZI_SOURCE}/nsfw-onlydomains.txt`,
    isEnabled: false,
    sampleDomains: ['adult-test.invalid'],
  },
  {
    id: 'scam',
    label: 'Scam & Fake Stores',
    desc: 'Blocks fraudulent shops and fake support portals',
    downloadUrl: `${HAGEZI_SOURCE}/fake-onlydomains.txt`,
    isEnabled: true,
    sampleDomains: ['scam-test.invalid'],
  },
  {
    id: 'social',
    label: 'Social Networks',
    desc: 'Optional focus mode blocking major social platforms',
    downloadUrl: `${HAGEZI_SOURCE}/social-onlydomains.txt`,
    isEnabled: false,
    sampleDomains: ['facebook.com', 'instagram.com', 'tiktok.com', 'x.com', 'twitter.com', 'reddit.com'],
  },
];

export const DEFAULT_USER_SCRIPTS: UserScriptItem[] = [
  {
    id: 'script-clean-reader',
    name: 'Clean Reader Polish',
    description: 'Highlights external links and improves readability inside Reader View.',
    version: '1.0.0',
    match: ['*://*/*'],
    grants: ['GM.getValue', 'GM.setValue'],
    enabled: true,
    updatedAt: Date.now() - 86400000,
    code: `// ==UserScript==
// @name         Clean Reader Polish
// @description  Highlights external links and improves readability inside Reader View.
// @version      1.0.0
// @match        *://*/*
// @grant        GM.getValue
// @grant        GM.setValue
// ==/UserScript==

(function() {
  console.log('[Clint UserScript] Clean Reader Polish active');
})();`,
  },
];
