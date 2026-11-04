package com.qtech.zhimian.common.api;

public record ApiResponse<T>(String code, String message, T data) {
}
