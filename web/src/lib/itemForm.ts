import type { Item } from './types'

export type ItemForm = Pick<Item, 'name' | 'description' | 'category' | 'quantity' | 'user_note' | 'tags' | 'synonyms'>

/** With `withSuggestion`, empty fields are prefilled from the AI suggestion. */
export function toForm(item: Item, withSuggestion = false): ItemForm {
  const s = withSuggestion ? item.suggestion : null
  return {
    name: item.name || s?.name || '',
    description: item.description || s?.description || '',
    category: item.category || s?.category || '',
    quantity: item.quantity,
    user_note: item.user_note,
    tags: item.tags.length ? item.tags : (s?.tags ?? []),
    synonyms: item.synonyms.length ? item.synonyms : (s?.synonyms ?? []),
  }
}

/** Fills only the fields that are still empty from the AI suggestion; typed input stays. */
export function fillFromSuggestion(form: ItemForm, item: Item): ItemForm {
  const s = item.suggestion
  if (!s) return form
  return {
    ...form,
    name: form.name.trim() ? form.name : s.name || form.name,
    description: form.description.trim() ? form.description : s.description || form.description,
    category: form.category.trim() ? form.category : s.category || form.category,
    tags: form.tags.length ? form.tags : s.tags,
    synonyms: form.synonyms.length ? form.synonyms : s.synonyms,
  }
}

/** Body that restores an item to `item` (used by "Rückgängig"). */
export function restoreBody(item: Item): Record<string, unknown> {
  return {
    name: item.name,
    description: item.description,
    category: item.category,
    quantity: item.quantity,
    user_note: item.user_note,
    tags: item.tags,
    synonyms: item.synonyms,
    status: item.status,
  }
}
