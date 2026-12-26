import { ENGINES } from './Address';

export class Options {
  engine: number = 0;
  zoom: number = 100;
  font: number = 18;
  paper: number = 0;
  serif: boolean = false;
  dark: boolean = false;
  restore: boolean = true;
  images: boolean = true;
  scripts: boolean = true;
  tracking: boolean = true;
  block: boolean = true;
  history: boolean = true;
  gesture: boolean = true;
  homeCard: boolean = true;
  topBar: boolean = false;
  tabletTopBar: boolean = false;
  showSuggestions: boolean = true;
  showShortcuts: boolean = true;
  darkPages: boolean = true;
  systemFill: boolean = false;
  backgroundSleep: boolean = true;
  chooseDownload: boolean = false;
  autoUpdateCheck: boolean = true;
}

// JSON.parse alone silently replaces duplicate object keys, including escaped spellings.
export function requireUniqueKeys(source: string): void {
  const names: Set<string>[] = [];
  const tokens = /"(?:\\.|[^"\\])*"\s*:?|[{}]/g;
  let token = tokens.exec(source);
  while (token) {
    const part = token[0];
    if (part === '{') {
      if (names.length >= 80) { throw new Error('nesting'); }
      names.push(new Set<string>());
    } else if (part === '}') {
      names.pop();
    } else if (part.endsWith(':')) {
      const key = JSON.parse(part.slice(0, -1)) as string;
      const keys = names[names.length - 1];
      if (!keys || keys.has(key)) { throw new Error('duplicate key'); }
      keys.add(key);
    }
    token = tokens.exec(source);
  }
}

export function parseSettings(raw: string): Options {
  requireUniqueKeys(raw);
  const s = JSON.parse(raw) as Options;
  const keys = Object.keys(new Options());
  if (!s || Object.keys(s).some((field: string) => !keys.includes(field)) ||
    !Number.isInteger(s.engine) || s.engine < 0 || s.engine >= ENGINES.length ||
    !Number.isInteger(s.zoom) || s.zoom < 60 || s.zoom > 200 || !Number.isInteger(s.font) ||
    s.font < 14 || s.font > 32 || ![0, 1, 2].includes(s.paper) ||
    ![s.serif, s.dark, s.restore, s.images, s.scripts, s.tracking, s.block, s.history, s.gesture, s.homeCard]
      .every((v: boolean) => typeof v === 'boolean')) {
    throw new Error('invalid settings');
  }
  if (s.chooseDownload === undefined) { s.chooseDownload = false; }
  if (s.topBar === undefined) { s.topBar = false; }
  if (s.tabletTopBar === undefined) { s.tabletTopBar = false; }
  if (s.showShortcuts === undefined) { s.showShortcuts = true; }
  if (s.showSuggestions === undefined) { s.showSuggestions = true; }
  if (s.systemFill === undefined) { s.systemFill = false; }
  if (s.darkPages === undefined) { s.darkPages = true; }
  if (s.backgroundSleep === undefined) { s.backgroundSleep = true; }
  if (s.autoUpdateCheck === undefined) { s.autoUpdateCheck = true; }
  if (typeof s.autoUpdateCheck !== 'boolean') { throw new Error('invalid update preference'); }
  if (![s.chooseDownload, s.topBar, s.tabletTopBar, s.showShortcuts, s.showSuggestions, s.darkPages, s.systemFill, s.backgroundSleep]
    .every((v: boolean) => typeof v === 'boolean')) { throw new Error('invalid preferences'); }
  return s;
}

const ANDROID_ENGINES: number[] = [2, 3, 0, 1, 6, 7, 8, 9, 4, 5, 10];

interface Entry {
  type: string;
  value: number | boolean | string | string[];
}
interface AndroidBackup {
  format: number;
  values: Record<string, Entry>;
}

export interface RestoredSettings {
  options: Options;
  names: string[];
  skipped: number;
}

function expected(key: string): string {
  if (key === 'font_size_factor') { return 'float'; }
  if (key === 'save_bookmark_folder_id') { return 'long'; }
  if (key === 'jian_keep_alive_tab_ids') { return 'string_set'; }
  if (['search_engine', 'toolbar_position', 'tablet_toolbar_position', 'homepage_type', 'web_theme_choice',
    'homepage_background_choice', 'bookmark_sort_type', 'jian_addon_sort'].includes(key)) { return 'int'; }
  if (['custom_search_engine_url', 'homepage_url', 'homepage_background_url', 'collection_name',
    'collection_user', 'bar_addons_list'].includes(key)) { return 'string'; }
  if (['save_bookmark_folder', 'shortcut_drawer', 'first_launch', 'jian_safety_mode', 'java_script_enabled',
    'show_addons_in_bar', 'custom_search_engine', 'jian_darken_light_pages', 'launch_in_app', 'custom_addon_bool',
    'shown_disclaimer', 'auto_font_size', 'hide_url_bar', 'stack_from_bottom', 'show_tabs_in_grid',
    'tablet_tabs_in_grid', 'jian_normal_manual_tab_order', 'jian_private_manual_tab_order', 'jian_background_tab_sleep',
    'jian_save_site_passwords', 'swipe_to_refresh', 'jian_swipe_toolbar_tabs', 'remote_debugging',
    'prompt_external_downloader', 'show_url_protocol', 'search_suggestions', 'safe_browsing', 'tracking_protection',
    'show_shortcuts', 'load_shortcut_icons', 'trust_third_party_certs'].includes(key)) { return 'boolean'; }
  return '';
}

function validateEntry(key: string, entry: Entry): void {
  if (!entry || typeof entry !== 'object' || Object.keys(entry).length !== 2 ||
      (expected(key) && expected(key) !== entry.type)) { throw new Error('type conflict'); }
  const v = entry.value;
  if (entry.type === 'boolean' && typeof v === 'boolean') { return; }
  if (entry.type === 'string' && typeof v === 'string') { return; }
  if (entry.type === 'string_set' && Array.isArray(v) && v.every((el: string) => typeof el === 'string')) { return; }
  if (typeof v === 'number' && Number.isFinite(v)) {
    if (entry.type === 'float' && Math.abs(v) <= 3.4028235e38) { return; }
    if (entry.type === 'int' && Number.isInteger(v) && v >= -2147483648 && v <= 2147483647) { return; }
    if (entry.type === 'long' && Number.isSafeInteger(v)) { return; }
  }
  throw new Error('invalid value');
}

function legacy(source: string): AndroidBackup {
  const values: Record<string, Entry> = {};
  const pattern = /"([a-z0-9_]+)"="([^"]*)"/g;
  let at = 1;
  while (at < source.length - 1) {
    const match = pattern.exec(source);
    if (!match || match.index !== at) { throw new Error('bad record'); }
    const key = match[1];
    const type = expected(key);
    const raw = match[2];
    if (!type || Object.keys(values).includes(key)) { throw new Error('bad key'); }
    if (type === 'boolean' && /^(true|false)$/.test(raw)) {
      values[key] = { type: type, value: raw === 'true' };
    } else if (type === 'string') {
      values[key] = { type: type, value: raw };
    } else if (type === 'string_set' && /^\[(?:[\w-]+(?:, [\w-]+)*)?\]$/.test(raw)) {
      values[key] = { type: type, value: raw === '[]' ? [] : raw.slice(1, -1).split(', ') };
    } else if ((type === 'float' && /^-?\d+(?:\.\d+)?(?:[Ee][+-]?\d+)?$/.test(raw)) ||
        ((type === 'long' || type === 'int') && /^-?\d+$/.test(raw))) {
      values[key] = { type: type, value: Number(raw) };
    } else { throw new Error('bad value'); }
    at = pattern.lastIndex;
    if (at === source.length - 1) { break; }
    if (source[at++] !== ',' || at >= source.length - 1) { throw new Error('bad separator'); }
  }
  if (source[at] !== '}') { throw new Error('incomplete'); }
  return { format: 2, values: values };
}

export function androidSettings(source: string, current: Options): RestoredSettings {
  const raw = source.trim();
  requireUniqueKeys(raw);
  const backup = /^\{"[a-z0-9_]+"="/.test(raw) ? legacy(raw) : JSON.parse(raw) as AndroidBackup;
  if (!backup || backup.format !== 2 || Object.keys(backup).length !== 2 || !backup.values ||
    Array.isArray(backup.values) || typeof backup.values !== 'object') { throw new Error('unknown format'); }
  const options = parseSettings(JSON.stringify(current));
  const names: string[] = [];
  const keys = Object.keys(backup.values);
  for (const key of keys) {
    const entry = backup.values[key];
    validateEntry(key, entry);
    const v = entry.value;
    switch (key) {
      case 'search_engine':
        if (ANDROID_ENGINES[v as number] !== undefined) {
          options.engine = ANDROID_ENGINES[v as number]; names.push('搜索引擎');
        }
        break;
      case 'font_size_factor':
        options.zoom = Math.round((v as number) * 100); names.push('网页字号'); break;
      case 'web_theme_choice':
        if (v === 0 || v === 1) { options.dark = v === 1; names.push('主题'); }
        break;
      case 'toolbar_position':
      case 'tablet_toolbar_position':
        if (v !== 0 && v !== 1) { throw new Error('invalid position'); }
        if (key === 'toolbar_position') { options.topBar = v === 0; names.push('手机工具栏'); }
        else { options.tabletTopBar = v === 0; names.push('平板工具栏'); }
        break;
      case 'java_script_enabled': options.scripts = v === true; names.push('网页脚本'); break;
      case 'jian_swipe_toolbar_tabs': options.gesture = v === true; names.push('横滑切换'); break;
      case 'tracking_protection': options.tracking = v === true; names.push('跟踪防护'); break;
      case 'show_shortcuts': options.showShortcuts = v === true; names.push('首页快捷方式'); break;
      case 'jian_darken_light_pages': options.darkPages = v === true; names.push('深色网页'); break;
      case 'jian_background_tab_sleep': options.backgroundSleep = v === true; names.push('后台休眠'); break;
    }
  }
  return { options: parseSettings(JSON.stringify(options)), names: names, skipped: keys.length - names.length };
}

export function exportAndroid(s: Options): string {
  const data: AndroidBackup = { format: 2, values: {
    'search_engine': { type: 'int', value: ANDROID_ENGINES.indexOf(s.engine) },
    'font_size_factor': { type: 'float', value: s.zoom / 100 },
    'web_theme_choice': { type: 'int', value: s.dark ? 1 : 0 },
    'toolbar_position': { type: 'int', value: s.topBar ? 0 : 1 },
    'tablet_toolbar_position': { type: 'int', value: s.tabletTopBar ? 0 : 1 },
    'java_script_enabled': { type: 'boolean', value: s.scripts },
    'jian_swipe_toolbar_tabs': { type: 'boolean', value: s.gesture },
    'tracking_protection': { type: 'boolean', value: s.tracking },
    'show_shortcuts': { type: 'boolean', value: s.showShortcuts },
    'jian_darken_light_pages': { type: 'boolean', value: s.darkPages },
    'jian_background_tab_sleep': { type: 'boolean', value: s.backgroundSleep }
  } };
  return JSON.stringify(data);
}
