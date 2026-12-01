/** Ancho de papel soportado por los tickets. */
export type PaperWidth = 58 | 80;

export const PAPER_WIDTH_OPTIONS: Array<{ value: PaperWidth; label: string }> = [
  { value: 58, label: '58 mm (SUNMI / portátil)' },
  { value: 80, label: '80 mm (impresora estándar)' },
];
