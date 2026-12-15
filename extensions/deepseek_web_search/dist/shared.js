"use strict";
Object.defineProperty(exports, "__esModule", { value: true });
exports.errorMessage = errorMessage;
function errorMessage(error) {
    const message = error instanceof Error
        ? error.message.trim() || "Search operation failed"
        : error !== null && typeof error === "object" && "message" in error && typeof error.message === "string"
            ? error.message
            : "Search operation failed";
    const code = error !== null && typeof error === "object" && "code" in error && typeof error.code === "string"
        ? error.code.trim()
        : "";
    return code && !message.startsWith(`[${code}]`) ? `[${code}] ${message}` : message;
}
