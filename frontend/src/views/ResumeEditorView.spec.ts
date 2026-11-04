import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { createMemoryHistory, createRouter } from 'vue-router'

vi.mock('../api/resume', () => ({
  getResume: vi.fn(),
  createResume: vi.fn(),
  updateResume: vi.fn(),
  parseResumeFile: vi.fn(),
  polishText: vi.fn(),
}))

import { createResume, getResume, parseResumeFile } from '../api/resume'
import ResumeEditorView from './ResumeEditorView.vue'

function makeRouter() {
  return createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/resumes', component: { template: '<div />' } },
      { path: '/resumes/new', component: ResumeEditorView },
      { path: '/resumes/:id/edit', component: ResumeEditorView },
      { path: '/conversation', component: { template: '<div />' } },
    ],
  })
}

async function mountAt(path: string) {
  const router = makeRouter()
  await router.push(path)
  await router.isReady()
  const wrapper = mount(ResumeEditorView, { global: { plugins: [router] } })
  await flushPromises()
  return { wrapper, router }
}

describe('ResumeEditorView', () => {
  beforeEach(() => {
    vi.mocked(getResume).mockReset()
    vi.mocked(createResume).mockReset()
    vi.mocked(parseResumeFile).mockReset()
  })

  it('disables save and lists missing mandatory fields on a blank form', async () => {
    const { wrapper } = await mountAt('/resumes/new')
    const saveButton = wrapper.find('.editor-savebar button[type="submit"]')
    expect(saveButton.attributes('disabled')).toBeDefined()
    const hint = wrapper.find('.editor-savebar .missing-hint').text()
    expect(hint).toContain('姓名')
    expect(hint).toContain('目标岗位')
    expect(hint).toContain('技能')
    expect(hint).toContain('教育')
  })

  it('fills the form from a parsed pdf and marks parse success', async () => {
    vi.mocked(parseResumeFile).mockResolvedValue({
      rawText: '解析出的原文',
      structuredData: {
        contact: { name: '小明', city: '青岛' },
        targetRole: 'Java 后端',
        skills: ['Java'],
        education: [{ school: '青岛理工大学', degree: '本科', major: '软件工程', period: '2021-2025' }],
        workExperience: [],
        projects: [],
        honors: [],
      },
    })
    const { wrapper } = await mountAt('/resumes/new')
    const fileInput = wrapper.find('.pdf-import-banner input[type="file"]')
    const file = new File(['%PDF'], 'resume.pdf', { type: 'application/pdf' })
    Object.defineProperty(fileInput.element, 'files', { value: [file] })
    await fileInput.trigger('change')
    await flushPromises()
    expect((wrapper.find('input[name="contactName"]').element as HTMLInputElement).value).toBe('小明')
    expect(wrapper.text()).toContain('请校对 AI 解析结果')
  })

  it('shows a manual-fill hint when pdf parsing fails', async () => {
    vi.mocked(parseResumeFile).mockRejectedValue(new Error('AI_OUTPUT_INVALID'))
    const { wrapper } = await mountAt('/resumes/new')
    const fileInput = wrapper.find('.pdf-import-banner input[type="file"]')
    Object.defineProperty(fileInput.element, 'files', { value: [new File(['x'], 'r.pdf')] })
    await fileInput.trigger('change')
    await flushPromises()
    expect(wrapper.find('.pdf-import-banner').text()).toContain('解析失败')
  })

  it('saves structured data with generated raw text when mandatory fields are complete', async () => {
    vi.mocked(createResume).mockResolvedValue({ id: 11 } as never)
    const { wrapper } = await mountAt('/resumes/new')
    await wrapper.find('input[name="title"]').setValue('我的简历')
    await wrapper.find('input[name="contactName"]').setValue('小明')
    await wrapper.find('input[name="targetRole"]').setValue('Java 后端')
    const skillInput = wrapper.find('.skill-tag-input input')
    await skillInput.setValue('Java')
    await skillInput.trigger('keydown.enter')
    await wrapper.find('.editor-section-education .entry-add').trigger('click')
    await wrapper.find('input[name="school-0"]').setValue('青岛理工大学')
    await wrapper.find('form').trigger('submit')
    await flushPromises()
    const payload = vi.mocked(createResume).mock.calls[0][0]
    expect(payload.structuredData!.contact!.name).toBe('小明')
    expect(payload.rawText).toContain('姓名：小明')
    expect(payload.rawText).toContain('技能：Java')
    expect(payload.targetRole).toBe('Java 后端')
  })

  it('loads structured data into the form when editing', async () => {
    vi.mocked(getResume).mockResolvedValue({
      id: 5,
      title: '旧简历',
      versionNo: 1,
      rawText: '原文',
      targetRole: 'Java 后端',
      targetCity: '青岛',
      structuredData: {
        contact: { name: '小明' },
        targetRole: 'Java 后端',
        skills: ['Java'],
        education: [{ school: '青岛理工大学' }],
        workExperience: [],
        projects: [],
        honors: [],
      },
    } as never)
    const { wrapper } = await mountAt('/resumes/5/edit')
    expect((wrapper.find('input[name="title"]').element as HTMLInputElement).value).toBe('旧简历')
    expect((wrapper.find('input[name="contactName"]').element as HTMLInputElement).value).toBe('小明')
    expect(wrapper.text()).toContain('青岛理工大学')
  })

  it('exports the edited resume through the dedicated print layout', async () => {
    const print = vi.spyOn(window, 'print').mockImplementation(() => undefined)
    vi.mocked(getResume).mockResolvedValue({
      id: 5,
      title: 'Java 简历',
      versionNo: 1,
      rawText: '完整简历正文',
      targetRole: 'Java 后端',
      structuredData: {
        contact: { name: '小明', email: 'test@example.com' },
        targetRole: 'Java 后端',
        skills: ['Java'],
        education: [{ school: '青岛理工大学' }],
        workExperience: [],
        projects: [],
        honors: [],
      },
    } as never)
    const { wrapper } = await mountAt('/resumes/5/edit')

    expect(wrapper.find('.resume-print-sheet').text()).toContain('小明')
    const printSheet = wrapper.get('.resume-print-sheet').element as HTMLElement
    Object.defineProperty(printSheet, 'scrollHeight', { configurable: true, value: 1200 })

    await wrapper.get('[data-test="export-pdf"]').trigger('click')
    await flushPromises()

    expect(print).toHaveBeenCalledOnce()
    expect(Number(printSheet.style.getPropertyValue('--resume-print-scale'))).toBeCloseTo(0.86, 2)

    window.dispatchEvent(new Event('afterprint'))
    expect(printSheet.style.getPropertyValue('--resume-print-scale')).toBe('')
    print.mockRestore()
  })

  it('blocks one-page PDF export when the resume would need to shrink below 75%', async () => {
    const print = vi.spyOn(window, 'print').mockImplementation(() => undefined)
    vi.mocked(getResume).mockResolvedValue({
      id: 5,
      title: 'Java Resume',
      versionNo: 1,
      rawText: 'Complete resume text',
      targetRole: 'Java Backend',
      structuredData: {
        contact: { name: 'Test User' },
        targetRole: 'Java Backend',
        skills: ['Java'],
        education: [{ school: 'QTech' }],
        workExperience: [],
        projects: [],
        honors: [],
      },
    } as never)
    const { wrapper } = await mountAt('/resumes/5/edit')
    const printSheet = wrapper.get('.resume-print-sheet').element as HTMLElement
    Object.defineProperty(printSheet, 'scrollHeight', { configurable: true, value: 1600 })

    await wrapper.get('[data-test="export-pdf"]').trigger('click')
    await flushPromises()

    expect(print).not.toHaveBeenCalled()
    expect(wrapper.get('.editor-export-error').text()).toBe('内容较多，请精简后再导出')
    print.mockRestore()
  })
})
