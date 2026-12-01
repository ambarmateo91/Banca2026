'use client';

import { useState } from 'react';
import { Label } from './label';
import { Button } from './button';
import {
  getPrintMethod,
  setPrintMethod,
  connectUSB,
  connectBluetooth,
  isSecureContextOk,
  isSunmiAvailable,
  getSunmiModel,
  getPaperWidth,
  setPaperWidth,
  type PrintMethod,
} from '@/lib/escpos';
import { PAPER_WIDTH_OPTIONS, type PaperWidth } from '@/lib/print-types';
import { Plug, CheckCircle2, AlertTriangle, Loader2 } from 'lucide-react';

export function PrinterSelect() {
  const [method, setMethod] = useState<PrintMethod>(() => getPrintMethod());
  const [paperWidth, setPaperWidthState] = useState<PaperWidth>(() => getPaperWidth());
  const [status, setStatus] = useState<'idle' | 'connecting' | 'connected' | 'error'>('idle');
  const [message, setMessage] = useState('');

  const sunmi = isSunmiAvailable();

  const doConnect = async (m: PrintMethod) => {
    if (m === 'system' || m === 'sunmi') return;
    setStatus('connecting');
    setMessage('');
    try {
      const name = m === 'usb' ? await connectUSB() : await connectBluetooth();
      setStatus('connected');
      setMessage(`Conectada: ${name}`);
    } catch (error) {
      setStatus('error');
      setMessage(error instanceof Error ? error.message : 'No se pudo conectar');
    }
  };

  const onChange = (value: string) => {
    const m = value as PrintMethod;
    setMethod(m);
    setPrintMethod(m);
    setStatus('idle');
    setMessage('');
    if (m === 'sunmi') {
      setStatus('connected');
      setMessage(`Impresora interna: ${getSunmiModel()}`);
      return;
    }
    if (m !== 'system') {
      void doConnect(m);
    }
  };

  const onPaperChange = (value: string) => {
    const width: PaperWidth = Number(value) === 58 ? 58 : 80;
    setPaperWidthState(width);
    setPaperWidth(width);
  };

  const secure = isSecureContextOk();
  const showConnect = (method === 'usb' || method === 'bluetooth') && status !== 'connected';

  return (
    <div className="space-y-3">
      <div className="space-y-2">
        <Label htmlFor="print-method">Método de impresión</Label>
        <div className="flex gap-2">
          <select
            id="print-method"
            value={method}
            onChange={(e) => onChange(e.target.value)}
            className="flex h-10 w-full rounded-md border border-input bg-background px-3 py-2 text-sm"
          >
            <option value="system">Sistema (diálogo)</option>
            <option value="usb">ESC/POS directo (USB)</option>
            <option value="bluetooth">ESC/POS directo (Bluetooth)</option>
            {sunmi && <option value="sunmi">SUNMI (impresora interna)</option>}
          </select>
          {showConnect && (
            <Button type="button" variant="outline" disabled={status === 'connecting'} onClick={() => doConnect(method)} title="Conectar impresora">
              {status === 'connecting' ? <Loader2 className="h-4 w-4 animate-spin" /> : <Plug className="h-4 w-4" />}
            </Button>
          )}
        </div>
      </div>

      <div className="space-y-2">
        <Label htmlFor="paper-width">Ancho de papel</Label>
        <select
          id="paper-width"
          value={paperWidth}
          onChange={(e) => onPaperChange(e.target.value)}
          className="flex h-10 w-full rounded-md border border-input bg-background px-3 py-2 text-sm"
        >
          {PAPER_WIDTH_OPTIONS.map((option) => (
            <option key={option.value} value={option.value}>
              {option.label}
            </option>
          ))}
        </select>
      </div>

      {method === 'usb' || method === 'bluetooth' ? (
        !secure && (
          <p className="text-xs text-red-500 flex items-center gap-1">
            <AlertTriangle className="h-3 w-3" />
            USB/Bluetooth requieren HTTPS o localhost
          </p>
        )
      ) : null}

      {!sunmi && (
        <p className="text-xs text-muted-foreground">
          Para usar la impresora interna del SUNMI V1s, abre la app Android instalada en el terminal.
        </p>
      )}

      {message && (
        <p className={`text-xs flex items-center gap-1 ${status === 'connected' ? 'text-green-600' : 'text-red-500'}`}>
          {status === 'connected' ? <CheckCircle2 className="h-3 w-3" /> : <AlertTriangle className="h-3 w-3" />}
          {message}
        </p>
      )}
    </div>
  );
}
