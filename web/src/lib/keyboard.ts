/** Shared guards for global keyboard shortcuts. */

/** The event target is a text entry (checkboxes and radios don't count). */
export function isTypingTarget(target: EventTarget | null): boolean {
  const el = target as HTMLElement | null
  if (!el) return false
  if (el.isContentEditable) return true
  if (el.tagName === 'INPUT') return !['checkbox', 'radio'].includes((el as HTMLInputElement).type)
  return ['TEXTAREA', 'SELECT'].includes(el.tagName)
}

/** A confirmation (Radix AlertDialog) is open: nothing may open on top of it. */
export function alertOpen(): boolean {
  return !!document.querySelector('[role="alertdialog"]')
}

/** A modal is open (Radix Dialog renders role="dialog", AlertDialog role="alertdialog"). */
export function dialogOpen(): boolean {
  return !!document.querySelector('[role="dialog"], [role="alertdialog"]')
}
