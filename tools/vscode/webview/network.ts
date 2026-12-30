import { button, empty, h, pairs, select, split, tabs } from './dom.ts';
import { VirtualList } from './list.ts';
import { ask, run, type Message } from './rpc.ts';
import { textView } from './text.ts';

type Call = {
  id: string; kind: string; tone: string | null; startTime: number; time: string; type: string; method: string; status: string; path: string;
  host: string; duration: string; size: string; statusOrder: number; durationOrder: number; sizeOrder: number;
};
type Column = { title: string; text: keyof Call; order: keyof Call };
type SocketMessage = { index: number; time: string; direction: string | null; label: string | null; text: string; size: string | null };

const COLUMNS: Column[] = [
  { title: 'Time', text: 'time', order: 'startTime' },
  { title: 'Type', text: 'type', order: 'type' },
  { title: 'Method', text: 'method', order: 'method' },
  { title: 'Status', text: 'status', order: 'statusOrder' },
  { title: 'Path', text: 'path', order: 'path' },
  { title: 'Host', text: 'host', order: 'host' },
  { title: 'Duration', text: 'duration', order: 'durationOrder' },
  { title: 'Size', text: 'size', order: 'sizeOrder' },
];
const KINDS: Record<string, string[]> = { All: ['REST', 'GRAPHQL', 'WEBSOCKET'], REST: ['REST'], GraphQL: ['GRAPHQL'], WebSocket: ['WEBSOCKET'] };
const STATUSES = [
  ['ALL', 'All statuses'], ['SUCCESS', '2xx'], ['REDIRECT', '3xx'], ['CLIENT', '4xx'], ['SERVER', '5xx'],
  ['ERRORS', 'Errors (4xx, 5xx, failed)'], ['PENDING', 'Pending / live'],
].map(([value, text]) => ({ value, text }));
const FILTER_DELAY_MS = 200;
const DRAG_SCROLL_MS = 30;

export class NetworkView {
  readonly element = h('main', { class: 'screen' });
  private readonly calls = new Map<string, Call>();
  private shown: Call[] = [];
  private total = 0;
  private selected: string | null = null;
  private sort = { column: COLUMNS[0], descending: false };
  private kind = 'All';
  private status = 'ALL';
  private paused = false;
  private tab = '';
  private waitingText = empty('Waiting for network traffic…', 'Use the app and its calls show up here.');
  private stopMessages = () => {};
  private refreshMessages: (() => void) | null = null;

  private readonly query = h('input', { type: 'search', placeholder: 'Filter by URL, operation, status or body', ariaLabel: 'Filter calls', class: 'filter' });
  private readonly speed = h('div');
  private readonly count = h('span', { class: 'hint grow end' });
  private readonly kinds = h('div');
  private readonly header = h('div', { class: 'call head' });
  private readonly details = h('div', { class: 'details' });
  private readonly placeholder = h('div', { class: 'placeholder' });
  private readonly pauseButton = button('Pause', () => this.pause(!this.paused), 'Stop or resume capturing new calls');
  private readonly list = new VirtualList<Call>((call) => this.row(call), (by) => this.move(by));
  private readonly body: HTMLElement;

  constructor() {
    let timer = 0;
    this.query.oninput = () => {
      clearTimeout(timer);
      timer = window.setTimeout(() => this.sendFilter(), FILTER_DELAY_MS);
    };
    this.body = split('across', 0.45, h('div', { class: 'calls' }, this.header, this.list.element, this.placeholder), this.details);
    this.element.append(
      h(
        'div', { class: 'bar' }, this.query, this.kinds,
        select(STATUSES, 'ALL', (value) => { this.status = value; this.sendFilter(); }, 'Status'),
        this.speed,
        this.count, this.pauseButton,
        button('Export HAR', () => run(ask('har')), 'Save the calls shown as an HTTP archive'),
        button('Clear', () => run(ask('clear'))),
      ),
      this.body,
    );
    this.element.onkeydown = (event) => { if (event.key === 'Escape') this.select(null); };
    this.drawKinds();
    this.drawHeader();
    this.drawDetails(null);
    this.update();
  }

  restarted(): void {
    this.apply({ reset: true, entries: [], removed: [], total: 0 });
    if (this.paused) run(ask('pause', { paused: true }));
    this.sendFilter();
  }

  setStatus({ state, throttling, speed, speeds }: Message): void {
    const label = throttling ? "Slow down the app's HTTP calls"
      : state === 'CONNECTED' ? 'Update the Peephole library in the app to slow down its calls' : 'Connect an app to slow down its calls';
    const element = select(speeds, speed, (value) => run(ask('speed', { speed: value })), label);
    element.disabled = !throttling;
    this.speed.replaceChildren(element);
  }

  setWaiting(element: HTMLElement): void {
    this.waitingText = element;
    this.update();
  }

  apply({ reset, entries, removed, total }: Message): void {
    if (reset) this.calls.clear();
    for (const call of entries as Call[]) this.calls.set(call.id, call);
    for (const id of removed as string[]) this.calls.delete(id);
    this.total = total;
    this.update();
    if (this.selected && total === 0) this.select(null);
    else if (this.selected && (entries as Call[]).some((call) => call.id === this.selected)) this.refreshDetails();
  }

  private update(): void {
    const { column, descending } = this.sort;
    const direction = descending ? -1 : 1;
    this.shown = [...this.calls.values()].sort((a, b) => {
      const [x, y] = [a[column.order]!, b[column.order]!];
      return x < y ? -direction : x > y ? direction : 0;
    });
    this.count.textContent = !this.total ? '' : this.shown.length === this.total ? `${this.total} calls` : `${this.shown.length} of ${this.total} calls`;
    this.placeholder.replaceChildren(...(this.shown.length ? [] : [this.emptyState()]));
    this.list.show(this.shown, column === COLUMNS[0] && !descending);
  }

  private emptyState(): HTMLElement {
    if (this.total) return empty('No calls match the filters', '', button('Clear filters', () => this.clearFilters()));
    if (this.paused) return empty('Recording is paused', "New calls aren't captured.", button('Resume', () => this.pause(false)));
    return this.waitingText;
  }

  private clearFilters(): void {
    this.query.value = '';
    this.kind = 'All';
    this.status = 'ALL';
    this.element.querySelector<HTMLSelectElement>('.bar select')!.value = 'ALL';
    this.drawKinds();
    this.sendFilter();
  }

  private sendFilter(): void {
    run(ask('filter', { query: this.query.value, kinds: KINDS[this.kind], status: this.status }));
  }

  private pause(paused: boolean): void {
    this.paused = paused;
    this.pauseButton.textContent = paused ? 'Resume' : 'Pause';
    this.update();
    run(ask('pause', { paused }));
  }

  private drawKinds(): void {
    this.kinds.replaceChildren(tabs(Object.keys(KINDS), this.kind, (kind) => {
      this.kind = kind;
      this.drawKinds();
      this.sendFilter();
    }));
  }

  private drawHeader(): void {
    this.header.replaceChildren(...COLUMNS.map((column) => {
      const arrow = this.sort.column !== column ? '' : this.sort.descending ? ' ↓' : ' ↑';
      return h('button', {
        type: 'button', class: column.text,
        onclick: () => {
          this.sort = { column, descending: this.sort.column === column && !this.sort.descending };
          this.drawHeader();
          this.update();
        },
      }, column.title + arrow);
    }));
  }

  private row(call: Call): HTMLElement {
    const row = h('div', { class: 'call row', data: { kind: call.kind, tone: call.tone ?? undefined }, onclick: () => this.select(call.id) },
      ...COLUMNS.map(({ text }) => h('span', { class: text, title: text === 'path' ? call.path : '' }, String(call[text]))));
    row.classList.toggle('selected', call.id === this.selected);
    return row;
  }

  private move(by: number): void {
    if (!this.shown.length) return;
    const index = Math.min(this.shown.length - 1, Math.max(0, this.shown.findIndex((call) => call.id === this.selected) + by));
    this.select(this.shown[index].id);
    this.list.reveal(index);
  }

  private select(id: string | null): void {
    if (id === this.selected) return;
    this.selected = id;
    this.list.draw();
    this.refreshMessages = null;
    if (id) this.refreshDetails();
    else this.drawDetails(null);
  }

  private refreshDetails(): void {
    const id = this.selected;
    if (this.refreshMessages) return this.refreshMessages();
    ask('details', { id }).then(
      (details) => { if (id === this.selected) this.drawDetails(details); },
      () => { if (id === this.selected) this.select(null); },
    );
  }

  private drawDetails(call: Message | null): void {
    this.stopMessages();
    this.refreshMessages = null;
    this.body.classList.toggle('single', !call);
    if (!call) return this.details.replaceChildren();
    const socket = call.kind === 'WEBSOCKET';
    const names = socket ? ['Messages', 'Overview', 'Handshake'] : ['Overview', 'Request', 'Response', ...(call.graphql ? ['GraphQL'] : [])];
    const tab = names.includes(this.tab) ? this.tab : socket ? 'Messages' : 'Response';
    const copy = (text: string, what: string) => button(text, () => run(ask('copy', { id: call.id, what }), 'Copied'));
    this.details.replaceChildren(
      h(
        'div', { class: 'bar title', data: { tone: call.tone ?? undefined } },
        h('span', { class: 'status' }, call.status), h('strong', {}, call.method), h('span', { class: 'grow url', title: call.url }, call.url),
        button('✕', () => this.select(null), 'Close details (Esc)'),
      ),
      h(
        'div', { class: 'bar' },
        tabs(names, tab, (name) => { this.tab = name; this.drawDetails(call); this.refreshDetails(); }),
        h('span', { class: 'grow' }), !socket && call.request && copy('Copy as cURL', 'curl'), copy('Copy URL', 'url'),
      ),
      this.content(call, tab, copy),
    );
  }

  private content(call: Message, tab: string, copy: (text: string, what: string) => HTMLElement): HTMLElement {
    switch (tab) {
      case 'Overview': return pairs(call.overview, '');
      case 'Request': return call.request ? exchange(call.request, copy('Copy Request', 'request')) : empty('No request');
      case 'Response':
        if (call.failure) return empty('Request failed', call.failure);
        return call.response ? exchange(call.response, copy('Copy Response', 'response')) : empty('Waiting for the response…');
      case 'GraphQL': return split('down', 0.65, textView(call.graphql.query), textView(call.graphql.variables));
      case 'Handshake': return split('down', 0.5, pairs(call.handshake.request, 'No request headers'), pairs(call.handshake.response, 'No response headers'));
      default: return this.messages(call.id);
    }
  }

  private messages(id: string): HTMLElement {
    let items: SocketMessage[] = [];
    let chosen = new Set<number>();
    let kept = new Set<number>();
    let anchor = -1;
    let loading = false;
    let stopped = false;
    const message = h('div', { class: 'details' }, empty('Select a message to see it in full'));
    const count = h('span', { class: 'hint grow' });
    const copy = (indexes?: number[]) => run(ask('copyMessages', { id, indexes }), 'Copied');
    const copyChosen = () => { if (chosen.size) copy([...chosen]); };
    const copyButton = button('Copy Selected', copyChosen);
    const mark = (indexes: Set<number>) => {
      chosen = indexes;
      count.textContent = chosen.size > 1 ? `${chosen.size} messages selected` : 'Drag over messages to select several';
      copyButton.disabled = !chosen.size;
      list.draw();
    };
    const show = () => {
      const shown = chosen;
      if (shown.size !== 1) return message.replaceChildren(empty(shown.size ? `${shown.size} messages selected` : 'Select a message to see it in full'));
      ask('message', { id, index: [...shown][0] }).then(
        (text) => { if (chosen === shown) message.replaceChildren(textView(text)); },
        (error: Error) => { if (chosen === shown) message.replaceChildren(empty(error.message)); },
      );
    };
    const choose = (index: number) => {
      kept = new Set();
      anchor = index;
      mark(new Set([index]));
      show();
    };
    const extendTo = (index: number) => {
      const range = items.filter((item) => item.index >= Math.min(anchor, index) && item.index <= Math.max(anchor, index));
      mark(new Set([...kept, ...range.map((item) => item.index)]));
    };
    const press = (event: PointerEvent) => {
      const index = items[list.indexAt(event.clientY)]?.index;
      if (event.button !== 0 || index === undefined || event.offsetX > list.element.clientWidth) return;
      if (event.shiftKey && anchor >= 0) {
        extendTo(index);
      } else if (event.ctrlKey || event.metaKey) {
        const on = !chosen.has(index);
        kept = new Set([...chosen].filter((other) => other !== index));
        anchor = index;
        mark(new Set(on ? [...kept, index] : kept));
      } else {
        kept = new Set();
        anchor = index;
        mark(new Set([index]));
      }
      let y = event.clientY;
      let last = index;
      const drag = () => {
        list.scrollTowards(y);
        const over = items[list.indexAt(y)]?.index ?? last;
        if (over !== last) extendTo(last = over);
      };
      const timer = window.setInterval(drag, DRAG_SCROLL_MS);
      dragging = true;
      list.element.setPointerCapture(event.pointerId);
      list.element.onpointermove = (move) => { y = move.clientY; drag(); };
      list.element.onlostpointercapture = () => {
        clearInterval(timer);
        dragging = false;
        list.element.onpointermove = list.element.onlostpointercapture = null;
        show();
      };
    };
    let dragging = false;
    const list = new VirtualList<SocketMessage>((item) => {
      const arrow = item.direction === 'SENT' ? '↑' : item.direction === 'RECEIVED' ? '↓' : '•';
      const row = h(
        'div', { class: 'message row', data: { direction: item.direction ?? undefined } },
        h('span', { class: 'arrow' }, arrow), h('span', { class: 'time' }, item.time),
        h('span', { class: 'grow' }, item.label ? `${item.label}  ${item.text}` : item.text), h('span', { class: 'hint' }, item.size ?? ''),
      );
      row.classList.toggle('selected', chosen.has(item.index));
      return row;
    }, (by) => {
      const next = items[Math.min(items.length - 1, Math.max(0, items.findIndex((item) => item.index === anchor) + by))];
      if (!next) return;
      choose(next.index);
      list.reveal(items.indexOf(next));
    });
    list.element.onpointerdown = press;
    list.element.addEventListener('keydown', (event) => {
      if (!(event.ctrlKey || event.metaKey) || (event.key !== 'a' && event.key !== 'c')) return;
      event.preventDefault();
      if (event.key === 'c') return copyChosen();
      mark(new Set(items.map((item) => item.index)));
      show();
    });
    mark(chosen);
    let again = false;
    const load = async () => {
      again = loading;
      if (loading) return;
      loading = true;
      try {
        const reply = await ask('messages', { id, from: (items.at(-1)?.index ?? -1) + 1 });
        if (stopped) return;
        items = [...items.filter((item) => item.index >= reply.first), ...reply.messages];
        list.show(items, !dragging);
      } catch {
        return;
      } finally {
        loading = false;
      }
      if (again) await load();
    };
    this.stopMessages = () => { stopped = true; };
    this.refreshMessages = () => {
      void load();
      ask('details', { id }).then((call) => {
        const status = this.details.querySelector('.title .status');
        if (stopped || !status) return;
        status.textContent = call.status;
        (status.parentElement as HTMLElement).dataset.tone = call.tone ?? '';
      }, () => {});
    };
    void load();
    const bar = h('div', { class: 'bar' }, count, copyButton, button('Copy All', () => copy()));
    return split('down', 0.5, h('div', { class: 'details' }, bar, list.element), message);
  }
}

let headersOpen = true;

function exchange({ headers, body }: Message, copyAll: HTMLElement): HTMLElement {
  const section = h('details', { class: 'headers', open: headersOpen }, h('summary', {}, headers.length ? `Headers (${headers.length})` : 'No headers'), pairs(headers, ''));
  section.ontoggle = () => { headersOpen = section.open; };
  return h('div', { class: 'exchange' }, headers.length ? section : null, textView(body, copyAll));
}
