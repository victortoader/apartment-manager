import React, { useRef, useEffect, useCallback } from 'react';
import { useTranslation } from 'react-i18next';

interface SignaturePadProps {
  /** PNG data URL of the signature, or '' when empty */
  value: string;
  onChange: (dataUrl: string) => void;
  width?: number;
  height?: number;
}

// The canvas is always mounted while the component is, so canvasRef.current is set in handlers and effects.
function SignaturePad({ value, onChange, width = 320, height = 150 }: SignaturePadProps) {
  const { t } = useTranslation();
  const canvasRef = useRef<HTMLCanvasElement>(null);
  const drawingRef = useRef(false);

  const context = () => canvasRef.current!.getContext('2d')!;

  const getPos = (e: React.PointerEvent<HTMLCanvasElement>) => {
    const canvas = canvasRef.current!;
    const rect = canvas.getBoundingClientRect();
    return {
      x: (e.clientX - rect.left) * (width / rect.width),
      y: (e.clientY - rect.top) * (height / rect.height)
    };
  };

  const redraw = useCallback((dataUrl: string) => {
    const canvas = canvasRef.current;
    if (!canvas) return;
    const ctx = canvas.getContext('2d')!;
    ctx.clearRect(0, 0, width, height);
    if (!dataUrl) return;
    const img = new Image();
    img.onload = () => ctx.drawImage(img, 0, 0, width, height);
    img.src = dataUrl;
  }, [width, height]);

  useEffect(() => {
    const canvas = canvasRef.current!;
    const ctx = canvas.getContext('2d')!;
    const ratio = window.devicePixelRatio || 1;
    canvas.width = width * ratio;
    canvas.height = height * ratio;
    ctx.scale(ratio, ratio);
    canvas.style.width = `${width}px`;
    canvas.style.height = `${height}px`;
    redraw(value);
  }, [width, height, value, redraw]);

  const strokeStart = (e: React.PointerEvent<HTMLCanvasElement>) => {
    e.preventDefault();
    e.stopPropagation();
    e.currentTarget.setPointerCapture && e.currentTarget.setPointerCapture(e.pointerId);
    drawingRef.current = true;
    const ctx = context();
    const pos = getPos(e);
    ctx.lineWidth = 2;
    ctx.lineCap = 'round';
    ctx.lineJoin = 'round';
    ctx.strokeStyle = '#000';
    ctx.beginPath();
    ctx.moveTo(pos.x, pos.y);
  };

  const strokeMove = (e: React.PointerEvent<HTMLCanvasElement>) => {
    if (!drawingRef.current) return;
    e.preventDefault();
    e.stopPropagation();
    const ctx = context();
    const pos = getPos(e);
    ctx.lineTo(pos.x, pos.y);
    ctx.stroke();
  };

  const strokeEnd = (e: React.PointerEvent<HTMLCanvasElement>) => {
    if (!drawingRef.current) return;
    e.preventDefault();
    e.stopPropagation();
    drawingRef.current = false;
    onChange(canvasRef.current!.toDataURL('image/png'));
  };

  const clear = () => {
    const ctx = context();
    ctx.clearRect(0, 0, width, height);
    onChange('');
  };

  return (
    <div className="signature-pad-wrap">
      <canvas
        ref={canvasRef}
        className="signature-pad"
        draggable={false}
        onPointerDown={strokeStart}
        onPointerMove={strokeMove}
        onPointerUp={strokeEnd}
        onPointerCancel={strokeEnd}
        onWheel={e => e.preventDefault()}
        onContextMenu={e => e.preventDefault()}
        onDragStart={e => e.preventDefault()}
      />
      <button type="button" className="btn-cancel small" onClick={clear}>{t('inspection.clearSignature')}</button>
    </div>
  );
}

export default SignaturePad;
