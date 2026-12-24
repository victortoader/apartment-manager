import heic2any from 'heic2any';

const MAX_DIMENSION = 1920;
const JPEG_QUALITY = 0.85;

/** Thrown by prepareImage when an iPhone HEIC/HEIF photo can't be converted in the browser. */
export class HeicConversionError extends Error {
  readonly isHeicConversionError = true;
}

export function isHeic(file: Blob | null | undefined): boolean {
  const type = (file && (file.type || '').toLowerCase()) || '';
  if (type === 'image/heic' || type === 'image/heif') return true;
  const name = ((file instanceof File && file.name) || '').toLowerCase();
  return name.endsWith('.heic') || name.endsWith('.heif');
}

async function loadImage(file: Blob): Promise<ImageBitmap | HTMLImageElement> {
  if ('createImageBitmap' in window) {
    try {
      return await createImageBitmap(file, { imageOrientation: 'from-image' });
    } catch (e) {
      // Some browsers fail createImageBitmap on certain images; fall through to <img>.
    }
  }
  return new Promise((resolve, reject) => {
    const url = URL.createObjectURL(file);
    const img = new Image();
    img.onload = () => {
      URL.revokeObjectURL(url);
      resolve(img);
    };
    img.onerror = () => {
      URL.revokeObjectURL(url);
      reject(new Error('Could not load image'));
    };
    img.src = url;
  });
}

export async function prepareImage(file: File): Promise<File>;
export async function prepareImage(file: File | null | undefined): Promise<File | null>;
export async function prepareImage(file: File | null | undefined): Promise<File | null> {
  if (!file) return null;

  let source: Blob = file;
  if (isHeic(file)) {
    try {
      const converted = await heic2any({
        blob: file,
        toType: 'image/jpeg',
        quality: JPEG_QUALITY
      });
      source = Array.isArray(converted) ? converted[0] : converted;
    } catch (e) {
      throw new HeicConversionError(`HEIC conversion failed: ${e instanceof Error && e.message ? e.message : e}`);
    }
  }

  const image = await loadImage(source);

  const width = image.width || (image instanceof HTMLImageElement ? image.naturalWidth : 0);
  const height = image.height || (image instanceof HTMLImageElement ? image.naturalHeight : 0);

  if (!width || !height) {
    throw new Error('Could not read image dimensions');
  }

  const scale = Math.min(1, MAX_DIMENSION / Math.max(width, height));

  // If the image is already small and it is a normal (non-HEIC) source,
  // return it as-is to avoid unnecessary recompression.
  if (scale === 1 && !isHeic(file)) {
    return file;
  }

  const targetWidth = Math.round(width * scale);
  const targetHeight = Math.round(height * scale);

  const canvas = document.createElement('canvas');
  canvas.width = targetWidth;
  canvas.height = targetHeight;
  const ctx = canvas.getContext('2d');
  if (!ctx) {
    throw new Error('Could not get a 2D canvas context');
  }
  ctx.drawImage(image, 0, 0, targetWidth, targetHeight);

  const blob = await new Promise<Blob | null>((resolve) => canvas.toBlob(resolve, 'image/jpeg', JPEG_QUALITY));
  if (!blob) {
    throw new Error('Could not encode resized image');
  }

  const baseName = (file.name || 'photo').replace(/\.[^/.]+$/, '') || 'photo';
  return new File([blob], `${baseName}.jpg`, { type: 'image/jpeg' });
}
