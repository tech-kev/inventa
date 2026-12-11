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
