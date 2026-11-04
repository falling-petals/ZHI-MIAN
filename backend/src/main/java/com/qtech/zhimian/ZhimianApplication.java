package com.qtech.zhimian;

import com.qtech.zhimian.job.search.JobSearchProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
@EnableConfigurationProperties(JobSearchProperties.class)
public class ZhimianApplication {

    public static void main(String[] args) {
        SpringApplication.run(ZhimianApplication.class, args);
    }
}
