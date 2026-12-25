// The glass of the phone menu for browsers that can bend what is behind an element (Chromium: backdrop-filter with an SVG filter).
// Safari and Firefox keep the plain CSS glass of DESIGN.md: they ignore url() here.   bend(element) once, and again when its size changes.
const NS = 'http://www.w3.org/2000/svg';
let host;
export const canBend = () => /Chrom(e|ium)\//.test(navigator.userAgent) && CSS.supports('backdrop-filter', 'url(#a)');

export function bend(el, { edge = 15, strength = 30, blur = 1.7 } = {}) {
  if (!canBend()) return;
  const w = Math.round(el.offsetWidth), h = Math.round(el.offsetHeight), r = Math.min(parseFloat(getComputedStyle(el).borderRadius) || h / 2, h / 2, w / 2);
  if (!w || !h || el.dataset.bent === `${w}x${h}`) return;
  el.dataset.bent = `${w}x${h}`;
  // The map: red and green say how far each point looks towards the middle; strongest at the rim, nothing inside.
  const c = document.createElement('canvas'), x = c.getContext('2d');
  c.width = w; c.height = h;
  const d = x.createImageData(w, h);
  const far = (px, py) => {
    const qx = Math.abs(px - w / 2) - w / 2 + r, qy = Math.abs(py - h / 2) - h / 2 + r;
    return Math.min(Math.max(qx, qy), 0) + Math.hypot(Math.max(qx, 0), Math.max(qy, 0)) - r;
  };
  for (let j = 0; j < h; j++) for (let i = 0; i < w; i++) {
    const nx = far(i + 1.5, j + .5) - far(i - .5, j + .5), ny = far(i + .5, j + 1.5) - far(i + .5, j - .5), n = Math.hypot(nx, ny) || 1;
    const e = Math.min(1, Math.max(0, 1 + far(i + .5, j + .5) / edge)), m = 1 - Math.sqrt(Math.max(1 - e * e, 0)), o = (j * w + i) * 4;
    d.data.set([127.5 - nx / n * m * 127, 127.5 - ny / n * m * 127, 128, 255], o);
  }
  x.putImageData(d, 0, 0);
  if (!host) { host = document.createElementNS(NS, 'svg'); host.setAttribute('style', 'position:absolute;width:0;height:0'); host.setAttribute('aria-hidden', 'true'); document.body.append(host); }
  const id = el.dataset.bend ||= 'bend-' + Math.random().toString(36).slice(2, 8);
  document.getElementById(id)?.remove();
  const f = document.createElementNS(NS, 'filter');
  f.id = id;
  for (const [k, v] of Object.entries({ filterUnits: 'userSpaceOnUse', 'color-interpolation-filters': 'sRGB', x: 0, y: 0, width: w, height: h })) f.setAttribute(k, v);
  // out = 0.70 x in + 0.14: dark gets lighter, bright gets darker.
  const mix = c => `<feFunc${c} type="linear" slope="0.70" intercept="0.14"/>`;
  f.innerHTML = `<feImage href="${c.toDataURL()}" x="0" y="0" width="${w}" height="${h}" result="m"/><feGaussianBlur in="SourceGraphic" stdDeviation="${blur}" result="b"/>
    <feDisplacementMap in="b" in2="m" scale="${strength * 2}" xChannelSelector="R" yChannelSelector="G" result="d"/><feComponentTransfer in="d">${mix('R')}${mix('G')}${mix('B')}</feComponentTransfer>`;
  host.append(f);
  el.style.background = 'none';
  el.style.backdropFilter = `url(#${id})`;
}
