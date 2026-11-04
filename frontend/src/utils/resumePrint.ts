export const MIN_RESUME_PRINT_SCALE = 0.75
export const A4_PRINTABLE_HEIGHT_PX = (297 - 24) * 96 / 25.4

export function resolveResumePrintScale(
  contentHeight: number,
  printableHeight = A4_PRINTABLE_HEIGHT_PX,
): number | null {
  if (!Number.isFinite(contentHeight) || contentHeight <= 0 || printableHeight <= 0) return null
  const scale = Math.min(1, printableHeight / contentHeight)
  return scale < MIN_RESUME_PRINT_SCALE ? null : scale
}
