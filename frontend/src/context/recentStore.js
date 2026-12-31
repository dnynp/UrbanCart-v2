import { createStore } from './createStore'
import { RECENTLY_VIEWED_LIMIT } from '@/utils/constants'

export const useRecentStore = createStore(
  (set) => ({
    ids: [],

    addRecent(id) {
      set((state) => ({
        ids: [id, ...state.ids.filter((entry) => entry !== id)].slice(0, RECENTLY_VIEWED_LIMIT),
      }))
    },

    clearRecent() {
      set({ ids: [] })
    },
  }),
  {
    name: 'urbancart-recent',
    version: 1,
    partialize: (state) => ({ ids: state.ids }),
  }
)
