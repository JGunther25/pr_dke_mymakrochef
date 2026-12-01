package jku.pr_dke.mymakrochef.ai;

import jku.pr_dke.mymakrochef.config.HarnessProperties;
import jku.pr_dke.mymakrochef.config.LlmProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties({LlmProperties.class, HarnessProperties.class})
public class LlmConfig {
}
