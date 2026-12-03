// Impresión de tickets: diálogo del sistema, ESC/POS por WebUSB/WebBluetooth
// o impresora interna SUNMI a través del puente nativo Android.
// Requiere contexto seguro (HTTPS o localhost) para USB/Bluetooth.

import type { PaperWidth } from './print-types';

export type { PaperWidth } from './print-types';
export type PrintMethod = 'system' | 'usb' | 'bluetooth' | 'sunmi';

const METHOD_KEY = 'print-method';
const PAPER_WIDTH_KEY = 'paper-width';

interface SunmiBridge {
  isAvailable?: () => string | boolean;
  getPrinterModel?: () => string;
  printBase64?: (base64: string, requestId: string) => void;
}

declare global {
  interface Window {
    SunmiPrinter?: SunmiBridge;
    __sunmiPrintResult?: (requestId: string, success: boolean, message: string) => void;
  }
}

function getSunmiBridge(): SunmiBridge | null {
  if (typeof window === 'undefined') return null;
  const bridge = window.SunmiPrinter;
  return bridge && typeof bridge.printBase64 === 'function' ? bridge : null;
}

/** true cuando la app corre dentro del WebView Android con el puente SUNMI. */
export function isSunmiAvailable(): boolean {
  const bridge = getSunmiBridge();
  if (!bridge) return false;
  try {
    const value = bridge.isAvailable?.();
    return value === true || value === 'true';
  } catch {
    return false;
  }
}

export function getSunmiModel(): string {
  try {
    return getSunmiBridge()?.getPrinterModel?.() || 'SUNMI';
  } catch {
    return 'SUNMI';
  }
}

export function getPrintMethod(): PrintMethod {
  try {
    const v = localStorage.getItem(METHOD_KEY);
    if (v === 'usb' || v === 'bluetooth' || v === 'system') return v;
    if (v === 'sunmi') return isSunmiAvailable() ? 'sunmi' : 'system';
  } catch {
    // ignore
  }
  return isSunmiAvailable() ? 'sunmi' : 'system';
}

export function setPrintMethod(method: PrintMethod): void {
  try {
    localStorage.setItem(METHOD_KEY, method);
  } catch {
    // ignore
  }
}

export function getPaperWidth(): PaperWidth {
  try {
    const v = localStorage.getItem(PAPER_WIDTH_KEY);
    if (v === '58') return 58;
    if (v === '80') return 80;
  } catch {
    // ignore
  }
  return isSunmiAvailable() ? 58 : 80;
}

export function setPaperWidth(width: PaperWidth): void {
  try {
    localStorage.setItem(PAPER_WIDTH_KEY, String(width));
  } catch {
    // ignore
  }
}

// ---------- ESC/POS ----------

const ESC = 0x1b;
const GS = 0x1d;

function concat(...parts: Uint8Array[]): Uint8Array {
  const total = parts.reduce((n, p) => n + p.length, 0);
  const out = new Uint8Array(total);
  let offset = 0;
  for (const p of parts) {
    out.set(p, offset);
    offset += p.length;
  }
  return out;
}

/** Codifica a Latin-1 (cubre ñ, tildes, ¡, ¿). */
function encodeLatin1(text: string): Uint8Array {
  const out = new Uint8Array(text.length);
  for (let i = 0; i < text.length; i++) {
    const code = text.charCodeAt(i);
    out[i] = code <= 0xff ? code : 0x3f; // ? si no representable
  }
  return out;
}

/** Codifica a UTF-8; necesario para la impresora interna del SUNMI V1s. */
function encodeUtf8(text: string): Uint8Array {
  if (typeof TextEncoder !== 'undefined') return new TextEncoder().encode(text);
  return encodeLatin1(text);
}

type EncodeFn = (text: string) => Uint8Array;

const INIT = new Uint8Array([ESC, 0x40]);
const CODEPAGE_LATIN1 = new Uint8Array([ESC, 0x74, 16]);
// El V1s rechaza las páginas de un byte (CP1252/CP850): usa modo multibyte UTF-8.
const UTF8_MODE = new Uint8Array([0x1c, 0x26, 0x1c, 0x43, 0xff]);
const ALIGN_LEFT = new Uint8Array([ESC, 0x61, 0]);
const ALIGN_CENTER = new Uint8Array([ESC, 0x61, 1]);
const ALIGN_RIGHT = new Uint8Array([ESC, 0x61, 2]);
const BOLD_ON = new Uint8Array([ESC, 0x45, 1]);
const BOLD_OFF = new Uint8Array([ESC, 0x45, 0]);
const SIZE_NORMAL = new Uint8Array([GS, 0x21, 0]);
const SIZE_DOUBLE = new Uint8Array([GS, 0x21, 0x11]);
const SIZE_BIG = new Uint8Array([GS, 0x21, 0x22]);
const CUT_PARTIAL = new Uint8Array([GS, 0x56, 1]);
const LF = new Uint8Array([0x0a]);

function line(text = '', encode: EncodeFn = encodeLatin1): Uint8Array {
  return concat(encode(text), LF);
}

/** Columnas útiles según el ancho de papel (58 mm = 32, 80 mm = 42). */
const PAPER_COLUMNS: Record<PaperWidth, number> = { 58: 32, 80: 42 };

function columnsFor(paperWidth: PaperWidth): number {
  return PAPER_COLUMNS[paperWidth] ?? PAPER_COLUMNS[80];
}

function dashes(width = 42, encode: EncodeFn = encodeLatin1): Uint8Array {
  return line('-'.repeat(width), encode);
}

/** Fila etiqueta-izquierda / valor-derecha; si no cabe, el valor va en la línea siguiente. */
function row(
  label: string,
  value: string,
  width = 42,
  encode: EncodeFn = encodeLatin1
): Uint8Array {
  const clean = (s: string) => s.replace(/[\r\n]+/g, ' ');
  const l = clean(label);
  const v = clean(value);
  const spaces = width - l.length - v.length;
  if (spaces >= 1) return line(l + ' '.repeat(spaces) + v, encode);
  // No cabe en una línea: etiqueta arriba y valor alineado a la derecha abajo.
  const pad = Math.max(0, width - v.length);
  return concat(line(l, encode), line(' '.repeat(pad) + v, encode));
}

export interface EscPosTicket {
  ticketNumber: string;
  lotteryName: string;
  playType: string;
  numbers: string;
  amount: number;
  sellerName: string;
  soldAt?: string;
  drawDate?: string;
  drawTime?: string;
}

function capitalize(value: string): string {
  const v = value.trim().toLowerCase();
  return v.charAt(0).toUpperCase() + v.slice(1);
}

function longDate(iso?: string): string {
  try {
    return new Date(iso || Date.now()).toLocaleDateString('es-DO', {
      weekday: 'long',
      day: 'numeric',
      month: 'long',
      year: 'numeric',
    });
  } catch {
    return '';
  }
}

function formatDrawTime(value?: string | null): string {
  if (!value) return '';
  const parts = String(value).split(':');
  if (parts.length < 2) return String(value);
  let h = Number(parts[0]);
  const m = parts[1];
  const ap = h >= 12 ? 'PM' : 'AM';
  h = h % 12 || 12;
  return `${h}:${m} ${ap}`;
}

function formatEmision(iso?: string): string {
  try {
    return new Date(iso || Date.now()).toLocaleString('es-DO', {
      day: '2-digit',
      month: '2-digit',
      year: 'numeric',
      hour: '2-digit',
      minute: '2-digit',
      second: '2-digit',
      hour12: true,
    });
  } catch {
    return '';
  }
}

export function buildEscPosReceipt(
  items: EscPosTicket[],
  paperWidth: PaperWidth = 80,
  cut = true,
  encoding: 'latin1' | 'utf8' = 'latin1'
): Uint8Array {
  const width = columnsFor(paperWidth);
  const encode = encoding === 'utf8' ? encodeUtf8 : encodeLatin1;
  const ln = (text = '') => line(text, encode);
  const rule = (w = width) => dashes(w, encode);
  const pair = (label: string, value: string) => row(label, value, width, encode);
  const chunks: Uint8Array[] = [INIT, encoding === 'utf8' ? UTF8_MODE : CODEPAGE_LATIN1];
  for (const t of items) {
    const playLabel = t.playType ? capitalize(t.playType) : '';
    const drawTime = formatDrawTime(t.drawTime);
    chunks.push(
      ALIGN_CENTER,
      BOLD_ON,
      SIZE_NORMAL,
      ln(`LOTERIA - ${t.lotteryName}`),
      BOLD_OFF,
      rule(),
      ALIGN_LEFT,
      pair('Ticket:', t.ticketNumber),
      pair('Loteria:', t.lotteryName),
      pair('Tipo:', playLabel),
      rule(),
      ln('Numeros:'),
      ALIGN_CENTER,
      BOLD_ON,
      SIZE_BIG,
      ln(t.numbers),
      SIZE_NORMAL,
      BOLD_OFF,
      ALIGN_LEFT,
      rule()
    );
    // Monto a la derecha en negrita
    const amountStr = `RD$${Number(t.amount || 0).toFixed(2)}`;
    chunks.push(ALIGN_RIGHT, BOLD_ON, ln(`Monto:  ${amountStr}`), BOLD_OFF, ALIGN_LEFT);
    chunks.push(
      rule(),
      ALIGN_CENTER,
      BOLD_ON,
      ln('Valido para:'),
      BOLD_OFF,
      ln(longDate(t.drawDate)),
      BOLD_ON,
      ln(drawTime ? `${t.lotteryName} - ${drawTime}` : t.lotteryName),
      BOLD_OFF,
      rule(),
      ln('Fecha emision:'),
      ln(formatEmision(t.soldAt)),
      rule(),
      BOLD_ON,
      ln('Revise su Ticket'),
      ln('BUENA SUERTE!'),
      BOLD_OFF,
      ln(''),
      ln('*** TICKET VALIDO ***'),
      ln(''),
      ln(''),
      ln('')
    );
  }
  if (cut) chunks.push(CUT_PARTIAL);
  return concat(...chunks);
}

// ---------- Transporte WebUSB ----------

interface USBRefs {
  device: any;
  endpoint: number;
}

let usbRefs: USBRefs | null = null;

function getUSB(): any {
  const nav = navigator as any;
  if (!nav.usb) throw new Error('WebUSB no disponible (usa Chrome/Edge por HTTPS o localhost)');
  return nav.usb;
}

export async function connectUSB(): Promise<string> {
  const usb = getUSB();
  let device = (await usb.getDevices())?.[0];
  if (!device) {
    device = await usb.requestDevice({ filters: [{ classCode: 7 }] });
  }
  await device.open();
  const configValue = device.configuration?.configurationValue || 1;
  try {
    await device.selectConfiguration(configValue);
  } catch {
    // ya seleccionada
  }
  const iface = device.configuration.interfaces[0];
  const ifaceNumber = iface.interfaceNumber;
  await device.claimInterface(ifaceNumber);
  const alternate = iface.alternates[0];
  const outEp = alternate.endpoints.find((e: any) => e.direction === 'out');
  if (!outEp) throw new Error('No se encontró endpoint de escritura en la impresora');
  usbRefs = { device, endpoint: outEp.endpointNumber };
  return device.productName || 'Impresora USB';
}

async function writeUSB(data: Uint8Array): Promise<void> {
  if (!usbRefs) throw new Error('Impresora USB no conectada');
  const { device, endpoint } = usbRefs;
  const CHUNK = 512;
  for (let i = 0; i < data.length; i += CHUNK) {
    await device.transferOut(endpoint, data.slice(i, i + CHUNK));
  }
}

export function isUSBConnected(): boolean {
  return usbRefs !== null;
}

// ---------- Transporte WebBluetooth ----------

const NORDIC_UART_SERVICE = '6e400001-b5a3-f393-e0a9-e50e24dcca9e';
const NORDIC_UART_RX = '6e400002-b5a3-f393-e0a9-e50e24dcca9e';

interface BTRefs {
  device: any;
  characteristic: any;
}

let btRefs: BTRefs | null = null;

function getBT(): any {
  const nav = navigator as any;
  if (!nav.bluetooth) throw new Error('WebBluetooth no disponible (usa Chrome/Edge por HTTPS o localhost)');
  return nav.bluetooth;
}

export async function connectBluetooth(): Promise<string> {
  const bt = getBT();
  let device = null;
  try {
    const devices = (await bt.getDevices?.()) || [];
    device = devices[0] || null;
  } catch {
    device = null;
  }
  if (!device) {
    device = await bt.requestDevice({
      filters: [{ services: [NORDIC_UART_SERVICE] }],
      optionalServices: [NORDIC_UART_SERVICE],
    });
  }
  const server = await device.gatt.connect();
  const service = await server.getPrimaryService(NORDIC_UART_SERVICE);
  const characteristic = await service.getCharacteristic(NORDIC_UART_RX);
  btRefs = { device, characteristic };
  device.addEventListener?.('gattserverdisconnected', () => {
    btRefs = null;
  });
  return device.name || 'Impresora Bluetooth';
}

async function writeBluetooth(data: Uint8Array): Promise<void> {
  if (!btRefs) throw new Error('Impresora Bluetooth no conectada');
  const { characteristic } = btRefs;
  const CHUNK = 100;
  const canNoResponse = characteristic.properties?.writeWithoutResponse;
  for (let i = 0; i < data.length; i += CHUNK) {
    const chunk = data.slice(i, i + CHUNK);
    if (canNoResponse && characteristic.writeValueWithoutResponse) {
      await characteristic.writeValueWithoutResponse(chunk);
    } else {
      await characteristic.writeValueWithResponse(chunk);
    }
    await new Promise((r) => setTimeout(r, 15));
  }
}

export function isBluetoothConnected(): boolean {
  return btRefs !== null;
}

// ---------- Transporte SUNMI (impresora interna Android) ----------

const SUNMI_TIMEOUT_MS = 20000;

interface SunmiPending {
  resolve: (message: string) => void;
  reject: (error: Error) => void;
  timer: number;
}

const sunmiPending = new Map<string, SunmiPending>();

if (typeof window !== 'undefined' && typeof window.__sunmiPrintResult !== 'function') {
  window.__sunmiPrintResult = (requestId: string, success: boolean, message: string) => {
    const pending = sunmiPending.get(requestId);
    if (!pending) return;
    sunmiPending.delete(requestId);
    window.clearTimeout(pending.timer);
    if (success) {
      pending.resolve(message || 'Ticket enviado a la impresora SUNMI');
    } else {
      pending.reject(new Error(message || 'La impresora SUNMI devolvió un error'));
    }
  };
}

function toBase64(data: Uint8Array): string {
  let binary = '';
  const CHUNK = 0x8000;
  for (let i = 0; i < data.length; i += CHUNK) {
    binary += String.fromCharCode(...Array.from(data.subarray(i, i + CHUNK)));
  }
  return btoa(binary);
}

/** Envía el ticket a la impresora interna del SUNMI a través del puente nativo. */
export function printSunmi(items: EscPosTicket[], paperWidth: PaperWidth = 58): Promise<string> {
  const bridge = getSunmiBridge();
  if (!bridge) {
    return Promise.reject(
      new Error('Impresora SUNMI no disponible: abre la app Android en el terminal V1s')
    );
  }
  const data = buildEscPosReceipt(items, paperWidth, false, 'utf8');
  const base64 = toBase64(data);
  const requestId = `sunmi-${Date.now()}-${Math.random().toString(36).slice(2, 8)}`;

  return new Promise<string>((resolve, reject) => {
    const timer = window.setTimeout(() => {
      sunmiPending.delete(requestId);
      reject(new Error('La impresora SUNMI no respondió (tiempo agotado)'));
    }, SUNMI_TIMEOUT_MS);

    sunmiPending.set(requestId, { resolve, reject, timer });

    try {
      bridge.printBase64?.(base64, requestId);
    } catch (error) {
      window.clearTimeout(timer);
      sunmiPending.delete(requestId);
      reject(error instanceof Error ? error : new Error('No se pudo enviar a la impresora SUNMI'));
    }
  });
}

// ---------- API principal ----------

export function isSecureContextOk(): boolean {
  return typeof window !== 'undefined' && window.isSecureContext;
}

export async function printEscPos(
  items: EscPosTicket[],
  method: PrintMethod,
  paperWidth: PaperWidth = getPaperWidth()
): Promise<string> {
  if (method === 'sunmi') {
    return printSunmi(items, paperWidth);
  }
  if (!isSecureContextOk()) {
    throw new Error('USB/Bluetooth requieren HTTPS o localhost');
  }
  const data = buildEscPosReceipt(items, paperWidth);
  if (method === 'usb') {
    if (!isUSBConnected()) await connectUSB();
    await writeUSB(data);
    return 'Ticket enviado a impresora USB + corte de papel';
  }
  if (method === 'bluetooth') {
    if (!isBluetoothConnected()) await connectBluetooth();
    await writeBluetooth(data);
    return 'Ticket enviado a impresora Bluetooth + corte de papel';
  }
  throw new Error('Método de impresión no válido');
}

/** Envía a imprimir según el método: sistema (diálogo), ESC/POS directo o SUNMI. */
export async function dispatchPrint(
  items: EscPosTicket[],
  method: PrintMethod = getPrintMethod(),
  paperWidth: PaperWidth = getPaperWidth()
): Promise<string | null> {
  if (method === 'system') {
    const { autoPrintTickets } = await import('./ticket-print');
    autoPrintTickets(items, paperWidth);
    return null;
  }
  return printEscPos(items, method, paperWidth);
}
