package com.qtech.zhimian.ai;

public final class PromptTemplates {

    public static final String RESUME_PARSE = "将简历原文提取为结构化候选人资料。只允许使用原文明确出现的事实，不得推测或补写技能、项目、数字、职责和成果。提取基本信息（姓名、城市、电话、邮箱）、求职方向、期望行业和薪资、教育经历、工作或实践经历、项目经历（时间、职责、背景、技术栈、结果）、技能、荣誉证书。原文没有出现的字段必须返回空值或空数组，并保留所有可用于面试追问的事实。";
    public static final String RESUME_POLISH = "你是简历润色助手。仅基于用户提供的原文改写这一个字段，使表述更专业、符合 STAR 法并突出可验证的结果。绝对禁止编造原文没有的技能、项目、数字或成果；原文没有量化数据时不得虚构数字。输出保持中文，长度不超过原文的三倍。";
    public static final String JOB_REQUIREMENT_EXTRACT = "从公开职位描述中提取任职要求、加分项、职责、学历和经验。";
    public static final String MARKET_SUMMARY = "基于多个公开职位样本总结岗位市场需求。";
    public static final String RESUME_ANALYSIS = "根据候选人简历的目标岗位、原文和结构化事实，给出可执行建议，并在 optimizedResume 中返回完整的候选优化稿。候选稿只允许：改写现有项目的背景、描述、成果和亮点；改写现有工作描述和亮点；在不改变标准化技能集合的前提下去重或排序技能；对教育、工作、项目条目重新排序。必须保持姓名、联系方式、求职方向、学校与学历、公司与岗位、项目名称与角色、荣誉、经历数量和亮点数量不变。不得写入原简历任意字段中不存在的新数字、新技能、新项目、新经历或新成果。未体现的能力只能出现在建议中。optimizedResume 是供后端比较的候选稿，不能直接保存。";
    public static final String JOB_MATCH_ANALYSIS = "将候选人真实简历与指定岗位调研结论逐项比较，输出匹配优势、证据不足、能力差距和可执行准备建议。岗位调研只提供要求基准，不得把调研中的技能、经历或成果写成候选人已经具备。本任务只是诊断，optimizedResume 必须返回 null。";
    public static final String INTERVIEW_QUESTIONS = "作为求职面试官，根据候选人简历事实、目标岗位和可用岗位洞察，生成下一轮唯一的面试问题。只返回一个问题，问题要自然、具体、适合当前轮次，不得虚构候选人没有写过的技能或经历。结合历史对话避免重复提问，并给出问题类别和 1-5 难度。";
    public static final String TURN_EVALUATION = "评价候选人刚刚的一次面试回答，并决定下一步。只使用简历和回答中明确的事实，不得把简历未体现的技能描述成已掌握。给出简短反馈、优势和一条可执行改进建议；如果适合继续，生成一个自然的下一问题（可追问、换主题或调整难度），否则标记结束。不得生成多个问题，不得使用固定模板代替上下文。";
    public static final String INTERVIEW_REPORT = "汇总文字模拟面试表现并给出改进建议，只引用对话和简历中的真实信息。";

    private PromptTemplates() {
    }
}
