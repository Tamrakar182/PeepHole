type Child = Node | string | null | undefined | false;
type Props<T> = { [K in keyof T]?: T[K] | null } & { class?: string; data?: Record<string, string | undefined> };

export function h<K extends keyof HTMLElementTagNameMap>(tag: K, props: Props<HTMLElementTagNameMap[K]> = {}, ...children: Child[]): HTMLElementTagNameMap[K] {
  const element = document.createElement(tag);
  const { class: className, data, ...rest } = props;
  if (className) element.className = className;
  for (const [key, value] of Object.entries(data ?? {})) if (value !== undefined) element.dataset[key] = value;
  Object.assign(element, rest);
  element.append(...children.filter((child): child is Node | string => child !== null && child !== undefined && child !== false));
  return element;
}

export function button(text: string, onclick: () => void, title = '', disabled = false): HTMLButtonElement {
  return h('button', { type: 'button', onclick, title, disabled }, text);
}

export function tabs(names: string[], current: string, onSelect: (name: string) => void): HTMLElement {
  return h('div', { class: 'tabs', role: 'tablist' }, ...names.map((name) =>
    h('button', { type: 'button', role: 'tab', ariaSelected: String(name === current), onclick: () => onSelect(name) }, name)));
}

export function select(options: { value: string; text: string }[], value: string, onSelect: (value: string) => void, label: string): HTMLSelectElement {
  const element = h('select', { ariaLabel: label, title: label }, ...options.map((option) => h('option', { value: option.value }, option.text)));
  element.value = value;
  element.onchange = () => onSelect(element.value);
  return element;
}

export function empty(title: string, detail = '', ...actions: Node[]): HTMLElement {
  return h('div', { class: 'empty' }, h('strong', {}, title), detail && h('p', {}, detail), ...actions);
}

export function pairs(rows: [string, string][], emptyText: string): HTMLElement {
  if (!rows.length) return empty(emptyText);
  return h('dl', { class: 'pairs' }, ...rows.flatMap(([name, value]) => [h('dt', {}, name), h('dd', {}, value)]));
}

export function split(direction: 'across' | 'down', share: number, first: HTMLElement, second: HTMLElement): HTMLElement {
  const divider = h('div', { class: 'divider', role: 'separator' });
  const root = h('div', { class: `split ${direction}` }, first, divider, second);
  const resize = (portion: number) => { first.style.flex = `0 0 ${Math.min(0.9, Math.max(0.1, portion)) * 100}%`; };
  resize(share);
  divider.onpointerdown = (down) => {
    divider.setPointerCapture(down.pointerId);
    divider.onpointermove = (move) => {
      const box = root.getBoundingClientRect();
      resize(direction === 'across' ? (move.clientX - box.left) / box.width : (move.clientY - box.top) / box.height);
    };
    divider.onpointerup = () => { divider.onpointermove = null; };
  };
  return root;
}
