import type { ResumeStructuredData } from '../types/api'

function line(label: string, value?: string | null): string[] {
  return value && value.trim() ? [`${label}：${value.trim()}`] : []
}

function joinParts(parts: Array<string | null | undefined>, separator = ' '): string {
  return parts
    .filter((part): part is string => !!part && !!part.trim())
    .map((part) => part.trim())
    .join(separator)
}

function withPeriod(text: string, period?: string | null): string {
  return period && period.trim() ? `${text}（${period.trim()}）` : text
}

export function generateRawText(data: ResumeStructuredData): string {
  const lines: string[] = []
  lines.push(...line('姓名', data.contact?.name))
  lines.push(...line('电话', data.contact?.phone))
  lines.push(...line('邮箱', data.contact?.email))
  lines.push(...line('目标岗位', data.targetRole))
  lines.push(...line('目标城市', data.contact?.city))
  lines.push(...line('目标行业', data.targetIndustry))
  lines.push(...line('期望薪资', data.expectedSalary))
  if (data.skills?.length) lines.push(`技能：${data.skills.join('、')}`)

  if (data.education?.length) {
    lines.push('教育背景：')
    for (const item of data.education) {
      lines.push(`- ${withPeriod(joinParts([item.school, item.major, item.degree]), item.period)}`)
    }
  }

  if (data.projects?.length) {
    lines.push('项目经历：')
    for (const item of data.projects) {
      lines.push(`- ${withPeriod(item.name?.trim() || '未命名项目', item.period)}`)
      lines.push(...line('  角色', item.role))
      lines.push(...line('  背景', item.background))
      lines.push(...line('  技术栈', item.technologyStack))
      lines.push(...line('  描述', item.description))
      lines.push(...line('  成果', item.result))
      if (item.highlights?.length) lines.push(`  亮点：${item.highlights.join('；')}`)
    }
  }

  if (data.workExperience?.length) {
    lines.push('实习/工作经历：')
    for (const item of data.workExperience) {
      lines.push(`- ${withPeriod(joinParts([item.organization, item.role]), item.period)}`)
      lines.push(...line('  描述', item.description))
      if (item.highlights?.length) lines.push(`  亮点：${item.highlights.join('；')}`)
    }
  }

  if (data.honors?.length) {
    lines.push('荣誉奖项：')
    for (const honor of data.honors) lines.push(`- ${honor}`)
  }

  return lines.join('\n')
}
