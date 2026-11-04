package com.qtech.zhimian.job.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

@TableName("job_market_summary")
public class JobMarketSummary {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long taskId;
    private String summaryData;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getTaskId() { return taskId; }
    public void setTaskId(Long taskId) { this.taskId = taskId; }
    public String getSummaryData() { return summaryData; }
    public void setSummaryData(String summaryData) { this.summaryData = summaryData; }
}
