package com.aitriage.integration;

import com.aitriage.common.IdCardUtils;
import org.springframework.stereotype.Component;

/**
 * 实名认证服务模拟：文档中的运营商三要素校验属于外部依赖。
 * 本版在本地完成姓名、证件号校验位、手机号格式校验，失败时按文档提示引导至线下窗口。
 */
@Component
public class MockRealNameVerifier implements RealNameVerifier {

    @Override
    public boolean verify(String name, String idCard, String phone) {
        if (name == null || name.isBlank() || name.length() < 2 || name.length() > 30) {
            return false;
        }
        if (name.matches("^\\d+$")) {
            return false;
        }
        return IdCardUtils.isValid(idCard) && IdCardUtils.isValidPhone(phone);
    }
}
