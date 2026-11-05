import { randomInt } from 'node:crypto';

// No 0/O/1/I so keys survive being read over the phone or typed from a screenshot.
const ALPHABET = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';

export function generateLicenseKey(groups = 4, size = 4): string {
  return Array.from({ length: groups }, () =>
    Array.from({ length: size }, () => ALPHABET[randomInt(ALPHABET.length)]).join('')).join('-');
}

export function normalizeLicenseKey(raw: string): string {
  return raw.toUpperCase().replace(/[^A-Z0-9]/g, '').replace(/(.{4})(?=.)/g, '$1-');
}

export const LICENSE_KEY_RE = /^[A-Z0-9]{4}(-[A-Z0-9]{4}){3}$/;
