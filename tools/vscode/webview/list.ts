import { h } from './dom.ts';

const ROW_HEIGHT = 22;
const EXTRA_ROWS = 10;

export class VirtualList<T> {
  readonly element: HTMLElement;
  private readonly space = h('div', { class: 'space' });
  private readonly render: (item: T, index: number) => HTMLElement;
  private items: T[] = [];

  constructor(render: (item: T, index: number) => HTMLElement, onMove: (by: number) => void) {
    this.render = render;
    this.element = h('div', { class: 'list', tabIndex: 0 }, this.space);
    this.element.onscroll = () => this.draw();
    this.element.onkeydown = (event) => {
      const by = { ArrowDown: 1, ArrowUp: -1 }[event.key];
      if (!by) return;
      event.preventDefault();
      onMove(by);
    };
    new ResizeObserver(() => this.draw()).observe(this.element);
  }

  show(items: T[], follow: boolean): void {
    const { scrollTop, clientHeight, scrollHeight } = this.element;
    const atEnd = scrollTop + clientHeight >= scrollHeight - 2 * ROW_HEIGHT;
    this.items = items;
    this.space.style.height = `${items.length * ROW_HEIGHT}px`;
    if (follow && atEnd) this.element.scrollTop = items.length * ROW_HEIGHT;
    this.draw();
  }

  reveal(index: number): void {
    const top = index * ROW_HEIGHT;
    const { scrollTop, clientHeight } = this.element;
    if (top < scrollTop) this.element.scrollTop = top;
    else if (top + ROW_HEIGHT > scrollTop + clientHeight) this.element.scrollTop = top + ROW_HEIGHT - clientHeight;
    this.draw();
  }

  indexAt(clientY: number): number {
    const top = this.element.getBoundingClientRect().top;
    const y = Math.min(this.element.clientHeight - 1, Math.max(0, clientY - top)) + this.element.scrollTop;
    return Math.min(this.items.length - 1, Math.floor(y / ROW_HEIGHT));
  }

  scrollTowards(clientY: number): void {
    const { top, bottom } = this.element.getBoundingClientRect();
    const beyond = clientY < top ? clientY - top : clientY > bottom ? clientY - bottom : 0;
    if (beyond) this.element.scrollTop += beyond / 4;
  }

  draw(): void {
    const { scrollTop, clientHeight } = this.element;
    const first = Math.max(0, Math.floor(scrollTop / ROW_HEIGHT) - EXTRA_ROWS);
    const last = Math.min(this.items.length, Math.ceil((scrollTop + clientHeight) / ROW_HEIGHT) + EXTRA_ROWS);
    this.space.replaceChildren(...this.items.slice(first, last).map((item, i) => {
      const row = this.render(item, first + i);
      row.style.top = `${(first + i) * ROW_HEIGHT}px`;
      return row;
    }));
  }
}
