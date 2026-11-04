import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import ChatComposer from './ChatComposer.vue'

describe('ChatComposer', () => {
  it('shows an explicit material button with a plus icon and keeps the attachment event', async () => {
    const wrapper = mount(ChatComposer)
    const button = wrapper.get('.attachment-button')

    expect(button.text()).toBe('上传 JD / 简历')
    expect(button.attributes('aria-label')).toBe('上传 JD / 简历')
    expect(button.attributes('title')).toBe('上传 JD / 简历')
    expect(button.find('.lucide-plus').exists()).toBe(true)
    expect(button.find('.lucide-paperclip').exists()).toBe(false)

    await button.trigger('click')
    expect(wrapper.emitted('attachment')).toHaveLength(1)
  })

  it('does not submit Enter while an IME composition is active', async () => {
    const wrapper = mount(ChatComposer)
    await wrapper.get('textarea').setValue('拼音')
    await wrapper.get('textarea').trigger('keydown', { key: 'Enter', isComposing: true })
    await wrapper.get('textarea').trigger('keydown', { key: 'Enter', keyCode: 229 })
    expect(wrapper.emitted('submit')).toBeUndefined()
  })

  it('emits a single submit for a regular Enter key', async () => {
    const wrapper = mount(ChatComposer)
    await wrapper.get('textarea').setValue('准备面试')
    await wrapper.get('textarea').trigger('keydown', { key: 'Enter' })
    expect(wrapper.emitted('submit')).toEqual([['准备面试']])
  })

  it('loads an edited message into the composer', async () => {
    const wrapper = mount(ChatComposer, { props: { draft: '原来的问题', editing: true } })

    expect((wrapper.get('textarea').element as HTMLTextAreaElement).value).toBe('原来的问题')
    expect(wrapper.text()).toContain('正在编辑')
  })
})
