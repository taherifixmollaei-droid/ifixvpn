/** In-process counters for ops visibility (reset on process restart). */
const counters: Record<string, number> = Object.create(null);

export function metricInc(name: string, by = 1): void {
  counters[name] = (counters[name] ?? 0) + by;
}

export function metricGet(name: string): number {
  return counters[name] ?? 0;
}

export function metricsSnapshot(): Record<string, number> {
  return { ...counters };
}
