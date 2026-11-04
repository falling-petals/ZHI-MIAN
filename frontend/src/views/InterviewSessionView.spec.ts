import { mount } from '@vue/test-utils'
import { describe, expect, it, vi } from 'vitest'
import InterviewSessionView from './InterviewSessionView.vue'

vi.mock('vue-router', () => ({
  useRouter: () => ({ push: vi.fn() }),
}))

vi.mock('../api/interview', () => ({
  getInterview: vi.fn().mockResolvedValue({
    id: 10,
    status: 'IN_PROGRESS',
    turns: [{ id: 1, turnNo: 1, question: '请介绍一次性能优化经历。', followUp: false }],
  }),
  submitInterviewAnswer: vi.fn(),
  finishInterview: vi.fn(),
  transcribeInterviewAudio: vi.fn(),
}))

import { submitInterviewAnswer } from '../api/interview'
import InterviewVoiceInput from '../components/InterviewVoiceInput.vue'

describe('InterviewSessionView', () => {
  it('允许提交非空短回答并拒绝空白回答', async () => {
    const wrapper = mount(InterviewSessionView, {
      props: { id: '10' },
      global: { stubs: { RouterLink: { template: '<a><slot /></a>' } } },
    })
    await vi.waitFor(() => expect(wrapper.find('textarea').exists()).toBe(true))
    await wrapper.find('textarea').setValue('   ')
    expect(wrapper.find('button[type="submit"]').attributes('disabled')).toBeDefined()
    await wrapper.find('textarea').setValue('太短')
    expect(wrapper.find('button[type="submit"]').attributes('disabled')).toBeUndefined()
  })

  it('inserts transcription at the caret and never auto-submits it', async () => {
    const wrapper = mount(InterviewSessionView, {
      props: { id: '10' },
      global: { stubs: { RouterLink: { template: '<a><slot /></a>' } } },
    })
    await vi.waitFor(() => expect(wrapper.find('textarea').exists()).toBe(true))
    const textarea = wrapper.get('textarea')
    await textarea.setValue('已有回答')
    ;(textarea.element as HTMLTextAreaElement).setSelectionRange(2, 2)

    wrapper.getComponent(InterviewVoiceInput).vm.$emit('transcribed', '语音补充')
    await wrapper.vm.$nextTick()

    expect((textarea.element as HTMLTextAreaElement).value).toBe('已有\n语音补充\n回答')
    expect(vi.mocked(submitInterviewAnswer)).not.toHaveBeenCalled()
  })
})
