import { pieSlices, share } from '../shared/chartData';
import pdfMake from 'pdfmake/build/pdfmake';
import fonts from 'pdfmake/build/vfs_fonts';
import type { Content, TDocumentDefinitions } from 'pdfmake/interfaces';
import { quantity, timestamp } from '../warehouse/api';
import type { OperationsReport } from './operationsReport';

export function downloadOperationsPdf(report: OperationsReport): Promise<void> {
  const forest = '#173a2e';
  const heading = (text: string): Content => ({ text, bold: true, fontSize: 12, color: forest, margin: [0, 10, 0, 4] });
  const content: Content[] = [
    { text: 'SOLEDIFY SYSTEMS', bold: true, color: forest, characterSpacing: 1.4 },
    { text: 'Operations summary', bold: true, fontSize: 25, color: forest, margin: [0, 4, 0, 3] },
    { text: 'Dashboard snapshot · ' + new Date(report.generatedAt).toLocaleString('en-IN', {
      dateStyle: 'medium', timeStyle: 'long',
    }), color: '#526256' },
  ];
  if (report.highlights) content.push({ text: report.highlights, margin: [0, 10, 0, 3] });
  if (report.stock.length) {
    content.push(heading('Stock by status'), { text: 'Units across visible warehouses', color: '#526256', margin: [0, 0, 0, 6] });
    for (const bar of report.stock) {
      const scale = 3;
      content.push({
        columns: [
          { text: bar.label, width: 83 },
          { width: 310, canvas: [
            { type: 'rect', x: 0, y: 2, w: 100 * scale, h: 7, color: '#edf2eb' },
            { type: 'rect', x: bar.start * scale, y: 2, w: bar.width * scale, h: 7, color: bar.color },
            { type: 'line', x1: bar.zero * scale, x2: bar.zero * scale, y1: 1, y2: 10, lineWidth: 0.5, lineColor: '#56685d' },
          ] },
          { text: quantity(bar.value), bold: true, alignment: 'right' },
        ],
        margin: [0, 0, 0, 4],
      });
    }
  }

  if (report.onHand.length) {
    const slices = pieSlices(report.onHand);
    content.push(heading('On-hand stock allocation'));
    if (slices.some(slice => slice.value > 0)) {
      const paths = slices.filter(slice => slice.value > 0)
        .map(slice => `<path fill="${slice.color}" d="${slice.path}"/>`).join('');
      content.push({ columnGap: 15, columns: [
        { svg: `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100">${paths}</svg>`, width: 76 },
        { stack: slices.map(slice => ({
          text: [
            { text: '●  ', color: slice.color },
            slice.label + '   ' + quantity(slice.value) + ' units   ·   ' + share.format(slice.fraction),
          ], margin: [0, 4, 0, 3],
        })) },
      ] });
    } else {
      content.push({ text: 'No percentage breakdown available for this balance.' });
    }
  }

  for (let i = 0; i < report.sections.length; i += 2) {
    content.push({
      columnGap: 20,
      columns: report.sections.slice(i, i + 2).map(section => ({
        width: 246,
        stack: [
          heading(section.title),
          { layout: 'lightHorizontalLines', table: {
            widths: ['*', 'auto'],
            body: section.rows.map(([label, value]) => [label, { text: value, alignment: 'right', bold: true }]),
          } },
        ],
      })),
    });
  }
  if (!report.sections.length) content.push({ text: 'No operational metrics are visible for this account.', margin: [0, 12, 0, 0] });
  if (report.movements.length) {
    content.push({ text: 'Recent stock movements', pageBreak: 'before', bold: true, fontSize: 18, color: forest, margin: [0, 0, 0, 8] });
    const headers = ['Date / time', 'Warehouse / bin', 'SKU / material', 'Type / reference', 'Units', 'Actor'];
    content.push({
      fontSize: 9, layout: 'lightHorizontalLines', table: {
        headerRows: 1, dontBreakRows: true, widths: [64, 75, '*', 98, 33, 67],
        body: [
          headers.map(text => ({ text, color: forest, bold: true, fillColor: '#edf2eb' })),
          ...report.movements.map(m => [
            timestamp(m.occurredAt), [m.warehouseName, m.warehouseCode, m.binCode].join('\n'),
            [m.sku, m.material].join('\n'), [m.movementType, m.reference].join('\n'),
            { text: (m.quantityDelta > 0 ? '+' : '') + quantity(m.quantityDelta), alignment: 'right' as const }, m.actor,
          ]),
        ],
      },
    });
  } else {
    content.push({ text: 'No recent stock movements in this snapshot.', margin: [0, 12, 0, 0] });
  }
  const document: TDocumentDefinitions = {
    info: { title: 'Soledify operations summary' },
    pageSize: 'A4', pageMargins: [40, 34, 40, 38], defaultStyle: { fontSize: 10, color: '#26392f' },
    content, footer: (page, count) => ({
      text: 'Soledify Systems   ·   ' + page + ' / ' + count, alignment: 'right',
      color: '#526256', fontSize: 8, margin: [40, 10, 40, 0],
    }),
  };
  const pdf = pdfMake.createPdf(document, undefined, undefined, fonts);
  return new Promise(resolve => pdf.download('soledify-operations-' + report.generatedAt.slice(0, 10) + '.pdf', resolve));
}
