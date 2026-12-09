// Entry point: Web Awesome theme and components, the bundled icons, then the dashboard's own components.
import '@awesome.me/webawesome/dist/styles/webawesome.css';
import '@awesome.me/webawesome/dist/components/badge/badge.js';
import '@awesome.me/webawesome/dist/components/button/button.js';
import '@awesome.me/webawesome/dist/components/callout/callout.js';
import '@awesome.me/webawesome/dist/components/card/card.js';
import '@awesome.me/webawesome/dist/components/checkbox/checkbox.js';
import '@awesome.me/webawesome/dist/components/copy-button/copy-button.js';
import '@awesome.me/webawesome/dist/components/details/details.js';
import '@awesome.me/webawesome/dist/components/dialog/dialog.js';
import '@awesome.me/webawesome/dist/components/divider/divider.js';
import '@awesome.me/webawesome/dist/components/dropdown/dropdown.js';
import '@awesome.me/webawesome/dist/components/dropdown-item/dropdown-item.js';
import '@awesome.me/webawesome/dist/components/format-bytes/format-bytes.js';
import '@awesome.me/webawesome/dist/components/icon/icon.js';
import '@awesome.me/webawesome/dist/components/input/input.js';
import '@awesome.me/webawesome/dist/components/number-input/number-input.js';
import '@awesome.me/webawesome/dist/components/option/option.js';
import '@awesome.me/webawesome/dist/components/radio/radio.js';
import '@awesome.me/webawesome/dist/components/radio-group/radio-group.js';
import '@awesome.me/webawesome/dist/components/relative-time/relative-time.js';
import '@awesome.me/webawesome/dist/components/select/select.js';
import '@awesome.me/webawesome/dist/components/spinner/spinner.js';
import '@awesome.me/webawesome/dist/components/tab/tab.js';
import '@awesome.me/webawesome/dist/components/tab-group/tab-group.js';
import '@awesome.me/webawesome/dist/components/tab-panel/tab-panel.js';
import '@awesome.me/webawesome/dist/components/textarea/textarea.js';
import '@awesome.me/webawesome/dist/components/toast/toast.js';
import '@awesome.me/webawesome/dist/components/toast-item/toast-item.js';
import '@awesome.me/webawesome/dist/components/tooltip/tooltip.js';
import { registerIconLibrary } from '@awesome.me/webawesome/dist/components/icon/library.js';
import './styles.css';
import { ICONS } from './icons';
import './components/index';

// The default icon library loads Font Awesome from a CDN; serve the icons we use from the bundle instead.
registerIconLibrary('default', {
  resolver: (name) => `data:image/svg+xml,${encodeURIComponent(ICONS[name] ?? ICONS['circle-question'])}`,
  mutator: (svg) => svg.setAttribute('fill', 'currentColor'),
});

// Web Awesome's dark theme is a class on <html>; follow the system setting.
const dark = window.matchMedia('(prefers-color-scheme: dark)');
const applyScheme = () => document.documentElement.classList.toggle('wa-dark', dark.matches);
applyScheme();
dark.addEventListener('change', applyScheme);

// Tenant switcher in the top bar: its items carry the target in data-href.
document.addEventListener('wa-select', (e: Event) => {
  const item = (e as CustomEvent<{ item: HTMLElement }>).detail?.item;
  const href = item?.dataset?.href;
  if (href) window.location.href = href;
});

// Narrow screens: the side navigation is a drawer under the top bar, opened by the burger button; a tap beside it
// or Escape closes it.
const shell = document.querySelector<HTMLElement>('.shell');
const menuToggle = document.querySelector<HTMLElement>('.menu-toggle');
const setMenu = (open: boolean) => {
  if (!shell || !menuToggle) return;
  const topbar = document.querySelector<HTMLElement>('.topbar');
  if (topbar) shell.style.setProperty('--dcd-topbar-height', `${topbar.offsetHeight}px`);
  shell.classList.toggle('nav-open', open);
  menuToggle.setAttribute('aria-expanded', String(open));
  menuToggle.querySelector('wa-icon')?.setAttribute('name', open ? 'xmark' : 'bars');
};
menuToggle?.addEventListener('click', () => setMenu(!shell?.classList.contains('nav-open')));
document.querySelector('.nav-backdrop')?.addEventListener('click', () => setMenu(false));
document.addEventListener('keydown', (e) => {
  if (e.key === 'Escape' && shell?.classList.contains('nav-open')) setMenu(false);
});
