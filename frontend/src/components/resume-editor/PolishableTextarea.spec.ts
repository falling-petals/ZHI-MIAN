import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'

vi.mock('../../api/resume', () => ({ polishText: vi.fn() }))

import { polishText } from '../../api/resume'
import PolishableTextarea from './PolishableTextarea.vue'

const baseProps = {
  modelValue: '做了一个外卖系统',
  fieldType: 'PROJECT_DESCRIPTION' as const,
  label: '项目描述',
}

describe('PolishableTextarea', () => {
  beforeEach(() => vi.mocked(polishText).mockReset())

  it('requests polish and shows the suggestion card', async () => {
    vi.mocked(polishText).mockResolvedValue({ polishedText: '专业版描述' })
    const wrapper = mount(PolishableTextarea, { props: baseProps })
    await wrapper.find('button.polish-button').trigger('click')
    await flushPromises()
    expect(polishText).toHaveBeenCalledWith({
      fieldType: 'PROJECT_DESCRIPTION',
      text: '做了一个外卖系统',
      context: undefined,
    })
    expect(wrapper.find('.polish-suggestion').text()).toContain('专业版描述')
  })

  it('applies the suggestion and closes the card', async () => {
    vi.mocked(polishText).mockResolvedValue({ polishedText: '专业版描述' })
    const wrapper = mount(PolishableTextarea, { props: baseProps })
    await wrapper.find('button.polish-button').trigger('click')
    await flushPromises()
    await wrapper.find('button.polish-apply').trigger('click')
    expect(wrapper.emitted('update:modelValue')!.at(-1)![0]).toBe('专业版描述')
    expect(wrapper.find('.polish-suggestion').exists()).toBe(false)
  })

  it('shows an error message when polish fails', async () => {
    vi.mocked(polishText).mockResolvedValue(Object.defineProperty({}, 'polishedText', {
      get() {
        throw new Error('boom')
      },
    }) as { polishedText: string })
    const wrapper = mount(PolishableTextarea, { props: baseProps })
    await wrapper.find('button.polish-button').trigger('click')
    await flushPromises()
    expect(wrapper.find('.polish-error').text()).toContain('润色暂不可用')
    expect(wrapper.emitted('update:modelValue')).toBeUndefined()
  })

  it('disables the polish button when text is empty', () => {
    const wrapper = mount(PolishableTextarea, { props: { ...baseProps, modelValue: '' } })
    expect(wrapper.find('button.polish-button').attributes('disabled')).toBeDefined()
  })
})
