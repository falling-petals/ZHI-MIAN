package com.qtech.zhimian.resume.parser;

import com.qtech.zhimian.ai.PromptTemplates;
import com.qtech.zhimian.ai.StructuredAiClient;
import org.junit.jupiter.api.Test;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ChatClientResumeParserTest {

    @Test
    void delegatesResumeTextToStructuredAiClient() {
        StructuredAiClient aiClient = mock(StructuredAiClient.class);
        ResumeStructuredData expected = new ResumeStructuredData("Java 后端", null, null, null);
        when(aiClient.call(PromptTemplates.RESUME_PARSE, "简历原文", ResumeStructuredData.class)).thenReturn(expected);

        ResumeParser parser = new ChatClientResumeParser(aiClient);

        parser.parse("简历原文");

        verify(aiClient).call(PromptTemplates.RESUME_PARSE, "简历原文", ResumeStructuredData.class);
    }
}
