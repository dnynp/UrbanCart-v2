import { useSyncExternalStore } from 'react'

/**
 * Minimal React store built on `useSyncExternalStore` (no external state
 * library). Exposes the hook + imperative API the app already uses:
 *
 *   const value = useStore((state) => state.items)  // in React (selector optional)
 *   useStore.getState().addItem(...)                // outside React
 *   useStore.setState({ items: [] })                // outside React (tests)
 *
 * `options` (all optional):
 *   name       LocalStorage key. When set, the (partialized) state is
 *              persisted on every change and rehydrated on creation,
 *              using the same `{ state, version }` envelope as before.
 *   version    Persisted envelope version.
 *   partialize Select the slice of state to persist.
 *   merge      Custom merge of persisted slice into the initial state.
 */
export function createStore(initializer, options = {}) {
  const { name, version = 1, partialize, merge } = options
  const listeners = new Set()
  let state

  const getState = () => state

  const setState = (partial) => {
    const next = typeof partial === 'function' ? partial(state) : partial
    if (!next || next === state) return
    state = { ...state, ...next }
    listeners.forEach((listener) => listener())
    if (name) {
      try {
        const slice = partialize ? partialize(state) : state
        localStorage.setItem(name, JSON.stringify({ state: slice, version }))
      } catch {
        // Storage unavailable/full: state still updates in memory.
      }
    }
  }

  const subscribe = (listener) => {
    listeners.add(listener)
    return () => listeners.delete(listener)
  }

  state = initializer(setState, getState)

  if (name) {
    try {
      const raw = localStorage.getItem(name)
      if (raw) {
        const persisted = JSON.parse(raw)?.state
        if (persisted && typeof persisted === 'object') {
          state = merge ? merge(persisted, state) : { ...state, ...persisted }
        }
      }
    } catch {
      // Corrupt/unavailable storage: keep the initial state.
    }
  }

  function useStore(selector) {
    const snapshot = useSyncExternalStore(subscribe, getState, getState)
    return selector ? selector(snapshot) : snapshot
  }

  useStore.getState = getState
  useStore.setState = setState
  useStore.subscribe = subscribe
  return useStore
}
