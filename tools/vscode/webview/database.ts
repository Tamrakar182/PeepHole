import { button, empty, h, select, split, tabs } from './dom.ts';
import { ask, run, type Message } from './rpc.ts';
import { textView } from './text.ts';

type Info = { name: string; kind: string; size: string | null; readOnly: string | null; unavailable: string | null };
type Table = { name: string; view: boolean; system: boolean };
type Grid = { grid: number; columns: { name: string; type: string; primaryKey: boolean }[]; rows: (string | null)[][] };
type Target = { database: string; table: string };

const SEARCH_DELAY_MS = 300;
const FOLLOW_MS = 2000;

export class DatabaseView {
  readonly element = h('main', { class: 'screen' });
  private app = '';
  private databases: Info[] = [];
  private readonly tables = new Map<string, Table[]>();
  private target: Target | null = null;
  private tab = 'Data';
  private sql = '';
  private sqlDatabase = '';
  private leave = () => {};
  private readonly tree = h('nav', { class: 'tree' });
  private readonly content = h('div', { class: 'details' });
  private visible = false;

  show(visible: boolean): void {
    this.visible = visible;
    if (!visible) this.leave();
    else if (this.app) this.drawContent();
  }

  setStatus({ serial, process, state, message, database }: Message): void {
    const app = state === 'CONNECTED' && database ? `${serial}/${process}` : '';
    if (app) {
      if (app === this.app) return;
      this.app = app;
      this.databases = [];
      this.tables.clear();
      this.target = null;
      this.element.replaceChildren(split('across', 0.2, this.tree, this.content));
      this.drawTree();
      this.drawContent();
      void this.load();
      return;
    }
    this.app = '';
    this.leave();
    this.element.replaceChildren(
      !process ? empty('No app selected', 'Connect an Android or iOS app to browse and edit its databases while it runs.')
        : state !== 'CONNECTED' ? empty('Waiting for the app…', message ?? '')
          : empty('Not available for this app', "Android apps need version 0.2.0 or newer of the Peephole library. React Native and Expo apps aren't supported yet."),
    );
  }

  private async load(): Promise<void> {
    const app = this.app;
    try {
      const databases: Info[] = await ask('databases');
      if (app !== this.app) return;
      this.databases = databases;
      this.drawTree();
      if (this.tab === 'SQL') this.drawContent();
      await Promise.all(databases.filter((info) => !info.unavailable).map((info) => this.loadTables(info.name)));
    } catch (error) {
      if (app === this.app) this.drawTree((error as Error).message);
    }
  }

  private async loadTables(database: string): Promise<void> {
    const app = this.app;
    const tables: Table[] = await ask('tables', { database });
    if (app !== this.app) return;
    this.tables.set(database, tables);
    if (this.target?.database === database && !tables.some((table) => table.name === this.target!.table)) {
      this.target = null;
      this.drawContent();
    }
    this.drawTree();
  }

  private drawTree(problem = ''): void {
    this.tree.replaceChildren(
      h('div', { class: 'bar' }, h('span', { class: 'hint grow' }, 'Databases'), button('Reload', () => void this.load())),
      problem && h('p', { class: 'problem' }, problem),
      ...this.databases.flatMap((info) => [
        h('div', { class: 'database', title: info.unavailable ?? info.readOnly ?? '' }, h('strong', {}, info.name),
          h('span', { class: 'hint' }, [info.kind, info.size, info.unavailable ?? (info.readOnly && 'read-only')].filter(Boolean).join(' · '))),
        ...(this.tables.get(info.name) ?? []).map((table) => {
          const current = this.target?.database === info.name && this.target.table === table.name;
          return h('button', {
            type: 'button', class: `table${current ? ' selected' : ''}${table.system ? ' system' : ''}`,
            onclick: () => {
              this.target = { database: info.name, table: table.name };
              this.tab = 'Data';
              this.drawTree();
              this.drawContent();
            },
          }, table.name + (table.view ? ' (view)' : ''));
        }),
      ]),
    );
  }

  private drawContent(): void {
    this.leave();
    this.leave = () => {};
    if (!this.visible) return;
    const body = this.tab === 'SQL' ? this.console() : this.target ? this.data(this.target) : empty('Select a table', 'Its rows show up here. Double-click a value to view or edit it.');
    this.content.replaceChildren(h('div', { class: 'bar' }, tabs(['Data', 'SQL'], this.tab, (tab) => {
      this.tab = tab;
      this.drawContent();
    })), body);
  }

  private data(target: Target): HTMLElement {
    const request = { offset: 0, orderBy: null as string | null, descending: false, search: '' };
    const rows = h('div', { class: 'grid' });
    const problem = h('p', { class: 'problem', hidden: true });
    const range = h('span', { class: 'hint' });
    const readOnly = h('span', { class: 'hint grow' });
    const search = h('input', { type: 'search', placeholder: 'Search in all columns', ariaLabel: 'Search in all columns' });
    const follow = h('input', { type: 'checkbox' });
    let pageSize = 100;
    let latest = 0;
    let shown = '';

    const fail = (error: Error) => {
      problem.textContent = error.message;
      problem.hidden = false;
    };
    const load = async () => {
      const current = ++latest;
      try {
        const reply = await ask('rows', { ...target, ...request });
        if (current !== latest) return;
        pageSize = reply.pageSize;
        if (!reply.rows.length && request.offset > 0) {
          request.offset = Math.max(0, Math.ceil(reply.total / pageSize) - 1) * pageSize;
          return void load();
        }
        problem.hidden = true;
        readOnly.textContent = reply.readOnly ? `Read-only: ${reply.readOnly}` : '';
        range.textContent = reply.total ? `${request.offset + 1}–${request.offset + reply.rows.length} of ${reply.total}` : '0 rows';
        previous.disabled = request.offset === 0;
        next.disabled = request.offset + pageSize >= reply.total;
        const signature = JSON.stringify([reply.rows, request.orderBy, request.descending]);
        const position = [rows.scrollLeft, rows.scrollTop];
        const open = (row: number, column: number) => run(openCell(reply.grid, row, column, load));
        rows.replaceChildren(grid(reply, request, sort, open));
        if (signature === shown) rows.scrollTo(position[0], position[1]);
        shown = signature;
      } catch (error) {
        if (current === latest) fail(error as Error);
      }
    };
    const sort = (column: string) => {
      if (request.orderBy !== column) Object.assign(request, { orderBy: column, descending: false });
      else if (!request.descending) request.descending = true;
      else Object.assign(request, { orderBy: null, descending: false });
      request.offset = 0;
      void load();
    };
    const page = (by: number) => {
      request.offset = Math.max(0, request.offset + by * pageSize);
      void load();
    };
    const previous = button('‹', () => page(-1), 'Previous page', true);
    const next = button('›', () => page(1), 'Next page', true);

    let searching = 0;
    search.oninput = () => {
      clearTimeout(searching);
      searching = window.setTimeout(() => {
        Object.assign(request, { search: search.value, offset: 0 });
        void load();
      }, SEARCH_DELAY_MS);
    };
    const following = window.setInterval(() => { if (follow.checked && !document.querySelector('dialog')) void load(); }, FOLLOW_MS);
    this.leave = () => {
      latest++;
      clearTimeout(searching);
      clearInterval(following);
    };
    void load();
    return h(
      'div', { class: 'screen' },
      h('div', { class: 'bar' }, search, button('Refresh', () => void load()), h('label', {}, follow, 'Auto-refresh'), readOnly, range, previous, next),
      problem, rows,
    );
  }

  private console(): HTMLElement {
    const usable = this.databases.filter((info) => !info.unavailable);
    if (!usable.length) return empty('No database to query');
    if (this.target) this.sqlDatabase = this.target.database;
    if (!usable.some((info) => info.name === this.sqlDatabase)) this.sqlDatabase = usable[0].name;
    const input = h('textarea', { value: this.sql, placeholder: 'SELECT * FROM …', spellcheck: false, ariaLabel: 'SQL' });
    const output = h('div', { class: 'details' }, empty('Run a query to see its result', 'Double-click a value to see all of it.'));
    const execute = async () => {
      const selection = input.value.slice(input.selectionStart, input.selectionEnd);
      const sql = selection.trim() ? selection : input.value;
      if (!sql.trim() || start.disabled) return;
      const database = this.sqlDatabase;
      start.disabled = true;
      try {
        const result = await ask('sql', { database, sql });
        const table: Grid | null = result.grid;
        output.replaceChildren(
          h('p', { class: 'hint summary' }, result.summary),
          table ? h('div', { class: 'grid' }, grid(table, null, null, (row, column) => run(openCell(table.grid, row, column, async () => {})))) : '',
        );
        if (result.modified) run(this.loadTables(database));
      } catch (error) {
        output.replaceChildren(h('p', { class: 'problem' }, (error as Error).message));
      } finally {
        start.disabled = false;
      }
    };
    const start = button('Run', () => void execute());
    start.classList.add('primary');
    input.oninput = () => { this.sql = input.value; };
    input.onkeydown = (event) => {
      if (event.key !== 'Enter' || !(event.metaKey || event.ctrlKey)) return;
      event.preventDefault();
      void execute();
    };
    return h(
      'div', { class: 'screen' },
      h(
        'div', { class: 'bar' },
        select(usable.map(({ name }) => ({ value: name, text: name })), this.sqlDatabase, (name) => {
          this.sqlDatabase = name;
          if (this.target?.database !== name) this.target = null;
          this.drawTree();
        }, 'Database'), start,
        h('span', { class: 'hint' }, `${navigator.platform.startsWith('Mac') ? '⌘' : 'Ctrl'} Enter runs the selection, or everything. Statements separated by ; run in one transaction.`),
      ),
      split('down', 0.3, input, output),
    );
  }
}

function grid(
  data: Grid, order: { orderBy: string | null; descending: boolean } | null, onSort: ((column: string) => void) | null, onOpen: (row: number, column: number) => void,
): HTMLElement {
  const table = h(
    'table', {},
    h('thead', {}, h('tr', {}, ...data.columns.map(({ name, type, primaryKey }) =>
      h('th', { title: type, class: onSort ? 'sortable' : '', onclick: () => onSort?.(name) },
        (primaryKey ? '⚷ ' : '') + name + (order?.orderBy !== name ? '' : order.descending ? ' ↓' : ' ↑'))))),
    h('tbody', {}, ...data.rows.map((row) => h('tr', {}, ...row.map((value) =>
      h('td', { class: value === null ? 'null' : '', tabIndex: -1 }, value ?? 'NULL'))))),
  );
  const open = (event: Event) => {
    const cell = (event.target as HTMLElement).closest('td');
    if (cell) onOpen((cell.parentElement as HTMLTableRowElement).sectionRowIndex, cell.cellIndex);
  };
  table.ondblclick = open;
  table.onkeydown = (event) => { if (event.key === 'Enter') open(event); };
  return table;
}

async function openCell(gridId: number, row: number, column: number, onChanged: () => Promise<void>): Promise<void> {
  const position = { grid: gridId, row, column };
  const cell = await ask('cell', position);
  const input = h('textarea', { value: cell.text, readOnly: !cell.editable, placeholder: cell.isNull ? 'NULL' : 'Empty', spellcheck: false, ariaLabel: cell.column });
  const problem = h('p', { class: 'problem', hidden: true });
  const dialog = h('dialog', { onclose: () => dialog.remove() });
  const change = (method: string, params: Message = {}) => ask(method, { ...position, ...params }).then(
    () => {
      dialog.close();
      return onChanged();
    },
    (error: Error) => {
      problem.textContent = error.message;
      problem.hidden = false;
    },
  );
  const save = button('Save', () => void change('update', { text: input.value }), '', !cell.isNull);
  save.classList.add('primary');
  input.oninput = () => { save.disabled = !cell.isNull && input.value === cell.text; };
  const remove = button('Delete Row', () => {
    if (remove.dataset.confirmed) void change('deleteRow');
    remove.dataset.confirmed = 'yes';
    remove.textContent = 'Really delete this row?';
  });
  dialog.append(
    h('div', { class: 'bar' }, h('strong', {}, cell.column), h('span', { class: 'hint grow' }, `${cell.type}${cell.isNull ? ' NULL' : ''}${cell.truncated ? ' · only the start is shown' : ''}`), button('✕', () => dialog.close(), 'Close')),
    cell.json ? textView(cell.json) : '',
    cell.json && !cell.editable ? '' : input,
    problem,
    h(
      'div', { class: 'bar' },
      button('Copy', () => run(ask('copyText', { text: cell.text }), 'Copied')),
      cell.editable && cell.nullable && !cell.isNull && button('Set NULL', () => void change('update', { text: null })),
      cell.deletable && remove, h('span', { class: 'grow' }), cell.editable && save,
    ),
  );
  document.body.append(dialog);
  dialog.showModal();
}
