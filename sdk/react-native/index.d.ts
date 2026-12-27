export interface PeepholeOptions {
  /** Your computer's address. Defaults to where the app's JavaScript was loaded from. */
  host?: string;
  /** Default 47800. */
  port?: number;
  /** Defaults to the name in the app's configuration. */
  appName?: string;
  /** Characters or bytes captured of each body. Default 256 * 1024. */
  maxBodySize?: number;
  /** Headers whose values are never sent. Default: Authorization, Proxy-Authorization, Cookie and Set-Cookie. */
  redactHeaders?: string[];
  /** Hosts whose calls are left alone, e.g. `['analytics.example.com']`. */
  ignoredHosts?: string[];
  /** Remembers an approved Android phone, e.g. AsyncStorage. */
  storage?: {
    getItem(key: string): Promise<string | null>;
    setItem(key: string, value: string): Promise<unknown>;
  };
}

/** Records `fetch`, `XMLHttpRequest` and `WebSocket`. Call it before any request; it does nothing in release builds. */
export function start(options?: PeepholeOptions): void;

/** Stops recording and disconnects. */
export function stop(): void;

/** Records another fetch implementation. The global one and `expo/fetch` are recorded already. */
export function inspectFetch<T extends (...args: any[]) => Promise<any>>(fetch: T): T;
