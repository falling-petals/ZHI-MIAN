import { describe, expect, it } from 'vitest'
import { generateRawText } from './resumeRawText'
import type { ResumeStructuredData } from '../types/api'

const full: ResumeStructuredData = {
  contact: { name: '小明', city: '青岛', phone: '15261726192', email: 'xm@example.com' },
  targetRole: 'Java 后端开发',
  targetIndustry: '互联网',
  expectedSalary: '8-10k',
  skills: ['Java', 'Spring Boot', 'Spring AI'],
  education: [{ school: '青岛理工大学', degree: '本科', major: '软件工程', period: '2021.09-2025.06' }],
  workExperience: [{ organization: '某公司', role: 'Java 开发实习生', period: '2024.07-2024.09', description: '参与订单服务开发', highlights: ['优化查询接口'] }],
  projects: [{ name: '苍穹外卖', period: '2024.03-2024.06', role: '后端开发', background: '外卖平台课程项目', technologyStack: 'Spring Boot / Redis', result: '完成下单与支付', description: '基于 Spring Boot 的外卖系统', highlights: ['实现下单', '实现支付'] }],
  honors: ['国家励志奖学金'],
}

describe('generateRawText', () => {
  it('renders every section from full structured data', () => {
    const text = generateRawText(full)
    expect(text).toContain('姓名：小明')
    expect(text).toContain('电话：15261726192')
    expect(text).toContain('邮箱：xm@example.com')
    expect(text).toContain('目标岗位：Java 后端开发')
    expect(text).toContain('目标城市：青岛')
    expect(text).toContain('目标行业：互联网')
    expect(text).toContain('期望薪资：8-10k')
    expect(text).toContain('技能：Java、Spring Boot、Spring AI')
    expect(text).toContain('教育背景：')
    expect(text).toContain('- 青岛理工大学 软件工程 本科（2021.09-2025.06）')
    expect(text).toContain('项目经历：')
    expect(text).toContain('- 苍穹外卖（2024.03-2024.06）')
    expect(text).toContain('  角色：后端开发')
    expect(text).toContain('  背景：外卖平台课程项目')
    expect(text).toContain('  技术栈：Spring Boot / Redis')
    expect(text).toContain('  描述：基于 Spring Boot 的外卖系统')
    expect(text).toContain('  成果：完成下单与支付')
    expect(text).toContain('  亮点：实现下单；实现支付')
    expect(text).toContain('实习/工作经历：')
    expect(text).toContain('- 某公司 Java 开发实习生（2024.07-2024.09）')
    expect(text).toContain('荣誉奖项：')
    expect(text).toContain('- 国家励志奖学金')
  })

  it('omits empty fields and empty sections', () => {
    const minimal: ResumeStructuredData = {
      contact: { name: '小明' },
      targetRole: 'Java 后端开发',
      skills: ['Java'],
      education: [{ school: '青岛理工大学', major: '软件工程' }],
      workExperience: [],
      projects: [],
      honors: [],
    }
    const text = generateRawText(minimal)
    expect(text).not.toContain('电话')
    expect(text).not.toContain('邮箱')
    expect(text).not.toContain('目标行业')
    expect(text).not.toContain('期望薪资')
    expect(text).not.toContain('项目经历')
    expect(text).not.toContain('实习/工作经历')
    expect(text).not.toContain('荣誉奖项')
    expect(text).toContain('- 青岛理工大学 软件工程')
  })
})
