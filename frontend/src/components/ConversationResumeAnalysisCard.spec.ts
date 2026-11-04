import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import ConversationResumeAnalysisCard from './ConversationResumeAnalysisCard.vue'
import type { ConversationAnalysisResultPayload } from '../types/api'

function payload(changes: ConversationAnalysisResultPayload['data']['optimizationChanges']): ConversationAnalysisResultPayload {
  return {
    analysisId: 31,
    mode: 'RESUME_OPTIMIZATION',
    resumeId: 12,
    jobResearchTaskId: null,
    data: { matchScore: 82, existingSkills: ['Java'], missingSkills: [], recommendations: [], optimizationChanges: changes },
  }
}

const textChange = {
  id: 'change-1',
  kind: 'TEXT_REWRITE' as const,
  section: 'PROJECTS' as const,
  field: 'PROJECT_DESCRIPTION' as const,
  label: '项目经历 1 · 描述',
  textRewrite: { entryIndex: 0, highlightIndex: null, before: '原项目描述', after: '优化后的项目描述' },
  skills: null,
  reorder: null,
}

describe('ConversationResumeAnalysisCard', () => {
  it('selects validated changes by default and updates button counts', async () => {
    const wrapper = mount(ConversationResumeAnalysisCard, {
      props: { payload: payload([textChange]) },
      global: { stubs: { RouterLink: { template: '<a><slot /></a>' } } },
    })

    expect(wrapper.text()).toContain('原文')
    expect(wrapper.text()).toContain('优化后')
    expect(wrapper.text()).toContain('应用 1 项并覆盖')

    await wrapper.get('input[type="checkbox"]').setValue(false)

    expect(wrapper.text()).toContain('应用 0 项并覆盖')
    expect(wrapper.findAll('.resume-analysis-save-actions button').every((button) => button.attributes('disabled') !== undefined)).toBe(true)
  })

  it('emits only mode and selected ids', async () => {
    const wrapper = mount(ConversationResumeAnalysisCard, {
      props: { payload: payload([textChange]) },
      global: { stubs: { RouterLink: { template: '<a><slot /></a>' } } },
    })

    await wrapper.findAll('.resume-analysis-save-actions button')[1].trigger('click')

    expect(wrapper.emitted('save')).toEqual([[{
      mode: 'NEW_VERSION', selectedChangeIds: ['change-1'],
    }]])
  })

  it('shows only the edit action when no safe changes exist', () => {
    const wrapper = mount(ConversationResumeAnalysisCard, {
      props: { payload: payload([]) },
      global: { stubs: { RouterLink: { template: '<a><slot /></a>' } } },
    })

    expect(wrapper.text()).toContain('本次未生成可安全应用的修改')
    expect(wrapper.find('.resume-analysis-save-actions').exists()).toBe(false)
  })
})
