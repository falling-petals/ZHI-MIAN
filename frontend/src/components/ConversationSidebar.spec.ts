import { mount } from '@vue/test-utils'
import { describe, expect, it, vi } from 'vitest'
import ConversationSidebar from './ConversationSidebar.vue'

describe('ConversationSidebar', () => {
  it('renders every loaded conversation instead of truncating at twelve', () => {
    vi.stubGlobal('matchMedia', vi.fn(() => ({ matches: false })))
    const conversations = Array.from({ length: 15 }, (_, index) => ({
      id: index + 1,
      title: `会话 ${index + 1}`,
      status: 'ACTIVE',
      createdAt: `2026-08-${String(index + 1).padStart(2, '0')}T10:00:00`,
    }))
    const wrapper = mount(ConversationSidebar, {
      props: { open: true, username: 'alice', conversations, hasMore: true },
      global: {
        stubs: { RouterLink: { props: ['to'], template: '<a :href="to"><slot /></a>' } },
      },
    })

    expect(wrapper.findAll('.recent-conversations > a')).toHaveLength(15)
    expect(wrapper.text()).toContain('全部会话')
  })

  it('requests another page when scrolling near the bottom', async () => {
    vi.stubGlobal('matchMedia', vi.fn(() => ({ matches: false })))
    const wrapper = mount(ConversationSidebar, {
      props: { open: true, username: 'alice', conversations: [], hasMore: true },
      global: {
        stubs: { RouterLink: { props: ['to'], template: '<a :href="to"><slot /></a>' } },
      },
    })
    const list = wrapper.get('.recent-conversations')
    Object.defineProperties(list.element, {
      scrollHeight: { value: 500 }, scrollTop: { value: 360 }, clientHeight: { value: 100 },
    })

    await list.trigger('scroll')

    expect(wrapper.emitted('loadMore')).toHaveLength(1)
  })

  it('offers load more when the first page does not create a scrollbar', async () => {
    vi.stubGlobal('matchMedia', vi.fn(() => ({ matches: false })))
    const wrapper = mount(ConversationSidebar, {
      props: { open: true, username: 'alice', conversations: [], hasMore: true },
      global: {
        stubs: { RouterLink: { props: ['to'], template: '<a :href="to"><slot /></a>' } },
      },
    })

    await wrapper.get('.conversation-history-state button').trigger('click')

    expect(wrapper.emitted('loadMore')).toHaveLength(1)
  })
})
