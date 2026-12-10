export type Slice = { label: string; value: number; detail?: string; color?: string };
const palette = ['#247257', '#b6782e', '#497ba0', '#886b97', '#8c9546', '#aa5860', '#4a6470'];

export function pieSlices(items: Slice[]) {
  if (items.some(item => !Number.isFinite(item.value) || item.value < 0)) return [];
  const total = items.reduce((sum, item) => sum + item.value, 0);
  let start = 0;
  return items.map((item, index) => {
    const fraction = total > 0 ? item.value / total : 0;
    const end = start + fraction;
    const point = (turn: number) => [50 + 49 * Math.sin(2 * Math.PI * turn), 50 - 49 * Math.cos(2 * Math.PI * turn)].join(' ');
    const path = fraction === 1
      ? 'M 50 1 A 49 49 0 1 1 50 99 A 49 49 0 1 1 50 1 Z'
      : 'M 50 50 L ' + point(start) + ' A 49 49 0 ' + (fraction > 0.5 ? '1' : '0') + ' 1 ' + point(end) + ' Z';
    start = end;
    return { ...item, color: item.color ?? palette[index % palette.length], path, fraction };
  });
}

export const share = new Intl.NumberFormat('en-IN', { style: 'percent', maximumFractionDigits: 1 });
