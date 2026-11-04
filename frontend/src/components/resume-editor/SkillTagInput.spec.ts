import { describe, expect, it } from 'vitest'
import { mount } from '@vue/test-utils'
import SkillTagInput from './SkillTagInput.vue'

function lastEmitted(wrapper: ReturnType<typeof mount>): string[] {
  const events = wrapper.emitted('update:modelValue')!
  return events.at(-1)![0] as string[]
}

describe('SkillTagInput', () => {
  it('adds a tag on enter and clears the input', async () => {
    const wrapper = mount(SkillTagInput, { props: { modelValue: ['Java'] } })
    const input = wrapper.find('input')
    await input.setValue('Spring Boot')
    await input.trigger('keydown.enter')
    expect(lastEmitted(wrapper)).toEqual(['Java', 'Spring Boot'])
    expect((input.element as HTMLInputElement).value).toBe('')
  })

  it('ignores duplicates and blank input', async () => {
    const wrapper = mount(SkillTagInput, { props: { modelValue: ['Java'] } })
    const input = wrapper.find('input')
    await input.setValue('Java')
    await input.trigger('keydown.enter')
    expect(wrapper.emitted('update:modelValue')).toBeUndefined()
    await input.setValue('   ')
    await input.trigger('keydown.enter')
    expect(wrapper.emitted('update:modelValue')).toBeUndefined()
  })

  it('removes a tag when clicking its remove button', async () => {
    const wrapper = mount(SkillTagInput, { props: { modelValue: ['Java', 'MySQL'] } })
    await wrapper.findAll('button.skill-tag-remove')[0].trigger('click')
    expect(lastEmitted(wrapper)).toEqual(['MySQL'])
  })
})
