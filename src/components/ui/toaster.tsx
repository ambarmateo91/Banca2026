import { useToast } from '@/hooks/use-toast';
import { AlertCircle, CheckCircle2 } from 'lucide-react';

export function Toaster() {
  const { toasts } = useToast();

  return (
    <div className="pointer-events-none fixed inset-x-0 top-3 z-[100] flex flex-col items-center gap-2 px-3 sm:inset-x-auto sm:right-4 sm:items-end">
      {toasts.map((toast) => {
        const variantClasses =
          toast.variant === 'destructive'
            ? 'border-[#fca5a5] bg-[#dc2626] text-white'
            : toast.variant === 'success'
              ? 'border-[#6ee7b7] bg-[#059669] text-white'
              : 'border-border bg-popover text-popover-foreground';

        const Icon =
          toast.variant === 'destructive'
            ? AlertCircle
            : toast.variant === 'success'
              ? CheckCircle2
              : null;

        return (
          <div
            key={toast.id}
            role="status"
            aria-live="polite"
            className={`pointer-events-auto w-full max-w-sm break-words rounded-lg border px-4 py-3 text-left shadow-2xl ${variantClasses}`}
          >
            <div className="flex items-start gap-3">
              {Icon && <Icon className="mt-0.5 h-5 w-5 shrink-0" aria-hidden="true" />}
              <div className="min-w-0 flex-1">
                <p className="text-base font-semibold leading-tight">{toast.title}</p>
                {toast.description && (
                  <p className="mt-0.5 text-sm leading-snug opacity-95">{toast.description}</p>
                )}
              </div>
            </div>
          </div>
        );
      })}
    </div>
  );
}
