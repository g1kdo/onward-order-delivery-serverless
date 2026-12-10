package com.onward.common;

import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.slf4j.helpers.NOPLoggerFactory;

import static org.junit.jupiter.api.Assertions.assertFalse;

class LoggingTest {

    @Test
    void slf4jLogsThroughLog4jInsteadOfDroppingEverything() {
        assertFalse(LoggerFactory.getILoggerFactory() instanceof NOPLoggerFactory,
                "SLF4J found no provider: application logs would never reach CloudWatch");
    }
}
