package com.AI.domain.agent.service.armory.matter.plugin;

import com.google.adk.plugins.LoggingPlugin;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

//默认插件
@Slf4j
@Service("myLogPlugin")
public class MyLogPlugin extends LoggingPlugin {
}
