import { flushPromises, mount } from '@vue/test-utils'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import ResumeListView from './ResumeListView.vue'
import { deleteResume, listResumes } from '../api/resume'

vi.mock('../api/resume', () => ({
  listResumes: vi.fn(),
  deleteResume: vi.fn(),
}))

const resume = {
  id: 12,
  title: 'Java 后端简历',
  versionNo: 2,
  rawText: '一段足够完整的简历正文内容用于展示',
  targetRole: 'Java 后端工程师',
  targetCity: '青岛',
}

describe('ResumeListView', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    vi.mocked(listResumes).mockResolvedValue([resume])
    vi.mocked(deleteResume).mockResolvedValue(undefined)
    vi.spyOn(window, 'confirm').mockReturnValue(true)
  })

  it('offers edit and confirmed delete actions', async () => {
    const wrapper = mount(ResumeListView, {
      global: {
        stubs: {
          RouterLink: {
            props: ['to'],
            template: '<a :data-to="to"><slot /></a>',
          },
        },
      },
    })
    await flushPromises()

    expect(wrapper.get('[data-test="edit-resume"]').attributes('data-to')).toBe('/resumes/12/edit')
    await wrapper.get('[data-test="delete-resume"]').trigger('click')
    await flushPromises()

    expect(deleteResume).toHaveBeenCalledWith(12)
    expect(wrapper.find('[data-resume-id="12"]').exists()).toBe(false)
  })
})
