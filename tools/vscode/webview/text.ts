import { button, h } from './dom.ts';
import { ask, run } from './rpc.ts';

export type Text = { text: string; language: string | null; meta: string; folds: [number, number][] };

const MAX_LINES = 5000;
const MAX_LINE_LENGTH = 10_000;
const TOKENS = /"(?:\\.|[^"\\])*"?(\s*:)?|-?\b\d+(?:\.\d+)?(?:[eE][+-]?\d+)?\b|\b(?:true|false|null|query|mutation|subscription|fragment|on)\b|\$\w+/g;

export function colorize(line: string): (string | HTMLElement)[] {
  const parts: (string | HTMLElement)[] = [];
  let end = 0;
  for (const token of line.matchAll(TOKENS)) {
    const text = token[0];
    const kind = token[1] !== undefined || text.startsWith('$') ? 'name' : text.startsWith('"') ? 'string' : /^[-\d]/.test(text) ? 'number' : 'keyword';
    parts.push(line.slice(end, token.index), h('span', { class: kind }, text));
    end = token.index + text.length;
  }
  parts.push(line.slice(end));
  return parts;
}

export function textView(content: Text, ...actions: HTMLElement[]): HTMLElement {
  const lines = content.text.split('\n');
  const colored = content.language === 'json' || content.language === 'graphql';
  const folds = new Map(content.folds);
  const collapsed = new Set<number>();

  const rows = lines.slice(0, MAX_LINES).map((line, index) => {
    const shown = line.length > MAX_LINE_LENGTH ? `${line.slice(0, MAX_LINE_LENGTH)} … (long line, open in an editor to see all)` : line;
    const last = folds.get(index);
    const gutter = h('span', { class: 'gutter', data: { line: String(index + 1) } });
    const row = h('div', { class: 'line' }, gutter, h('code', {}, ...(colored ? colorize(shown) : [shown]), '\n'));
    if (last !== undefined) {
      row.classList.add('foldable');
      row.dataset.rest = ` … ${lines[last].trim()}`;
      gutter.onclick = () => {
        if (!collapsed.delete(index)) collapsed.add(index);
        fold();
      };
    }
    return row;
  });

  function fold(): void {
    let hiddenUntil = -1;
    rows.forEach((row, index) => {
      row.hidden = index <= hiddenUntil;
      row.classList.toggle('collapsed', collapsed.has(index));
      if (!row.hidden && collapsed.has(index)) hiddenUntil = folds.get(index)!;
    });
  }

  let hits: Range[] = [];
  let hit = 0;
  const count = h('span', { class: 'hint' });
  const find = h('input', { type: 'search', placeholder: 'Find', ariaLabel: 'Find in this text', class: 'find' });

  function search(): void {
    hits = [];
    hit = 0;
    const needle = find.value.toLowerCase();
    if (needle) for (const row of rows) hits.push(...rangesOf(row.lastElementChild!, needle));
    showHit();
  }

  function showHit(): void {
    CSS.highlights.set('found', new Highlight(...hits));
    CSS.highlights.set('current', new Highlight(...hits.slice(hit, hit + 1)));
    count.textContent = !find.value ? '' : hits.length ? `${hit + 1}/${hits.length}` : 'Not found';
    const line = rows.findIndex((row) => hits[hit] && row.contains(hits[hit].startContainer));
    if (line < 0) return;
    for (const start of collapsed) if (line > start && line <= folds.get(start)!) collapsed.delete(start);
    fold();
    rows[line].scrollIntoView({ block: 'nearest' });
  }

  find.oninput = search;
  find.onkeydown = (event) => {
    if (event.key !== 'Enter' || !hits.length) return;
    hit = (hit + (event.shiftKey ? hits.length - 1 : 1)) % hits.length;
    showHit();
  };

  const foldAll = button('Collapse', () => {
    const expand = collapsed.size > 0;
    collapsed.clear();
    if (!expand) for (const start of folds.keys()) if (start > 0) collapsed.add(start);
    foldAll.textContent = expand ? 'Collapse' : 'Expand';
    fold();
  });

  return h(
    'section', { class: 'text' },
    h(
      'div', { class: 'bar' },
      h('span', { class: 'hint grow' }, content.meta), count, find, folds.size > 1 && foldAll,
      button('Open in Editor', () => run(ask('openText', { text: content.text, language: content.language }))),
      button('Copy', () => run(ask('copyText', { text: content.text }), 'Copied')), ...actions,
    ),
    h(
      'div', { class: 'lines' }, ...rows,
      lines.length > MAX_LINES && h('p', { class: 'hint' }, `${lines.length - MAX_LINES} more lines. Open the text in an editor to see all.`),
    ),
  );
}

function rangesOf(element: Element, needle: string): Range[] {
  const nodes: { node: Node; start: number }[] = [];
  const walker = document.createTreeWalker(element, NodeFilter.SHOW_TEXT);
  let text = '';
  while (walker.nextNode()) {
    nodes.push({ node: walker.currentNode, start: text.length });
    text += walker.currentNode.textContent;
  }
  const at = (offset: number): [Node, number] => {
    const { node, start } = nodes.findLast((entry) => entry.start <= offset)!;
    return [node, Math.min(offset - start, node.textContent!.length)];
  };
  const ranges: Range[] = [];
  const lower = text.toLowerCase();
  for (let i = lower.indexOf(needle); i >= 0; i = lower.indexOf(needle, i + needle.length)) {
    const range = document.createRange();
    range.setStart(...at(i));
    range.setEnd(...at(i + needle.length));
    ranges.push(range);
  }
  return ranges;
}
