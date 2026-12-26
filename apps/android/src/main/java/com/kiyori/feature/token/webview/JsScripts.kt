package com.kiyori.feature.token.webview

import com.kiyori.feature.token.network.DeepseekApiConstants

/** 用于WebView中执行的JavaScript脚本 */
object JsScripts {
    /** 获取页面详细信息的脚本 */
    fun getPageInfoScript(): String {
        return """
            (function() {
                // 页面基本信息
                const basicInfo = {
                    url: window.location.href,
                    title: document.title,
                    readyState: document.readyState,
                    referrer: document.referrer,
                    domain: document.domain
                };
                
                // DOM信息
                const domInfo = {
                    bodyExists: !!document.body,
                    headExists: !!document.head,
                    bodyChildCount: document.body ? document.body.childElementCount : 0,
                    scriptCount: document.scripts ? document.scripts.length : 0,
                    iframeCount: document.getElementsByTagName('iframe').length
                };

                // 汇总信息
                const pageInfo = {
                    basicInfo: basicInfo,
                    domInfo: domInfo,
                    timestamp: new Date().toISOString()
                };
                
                return JSON.stringify(pageInfo);
            })();
        """.trimIndent()
    }

    /** 获取API密钥的脚本 */
    fun getApiKeysScript(): String {
        return """
            (function() {
                // Utility function to safely get localStorage or sessionStorage
                function getFromStorage(key) {
                    try {
                        // Try localStorage first
                        if (localStorage.getItem(key)) {
                            return localStorage.getItem(key);
                        }
                        // Then try sessionStorage
                        if (sessionStorage.getItem(key)) {
                            return sessionStorage.getItem(key);
                        }
                        return null;
                    } catch (e) {
                        return null;
                    }
                }
                
                // Look for token in common storage keys
                let token = getFromStorage('token') || 
                            getFromStorage('auth_token') || 
                            getFromStorage('accessToken') ||
                            getFromStorage('id_token') ||
                            getFromStorage('access_token');
                
                if (!token) { Android.onError("AUTH_REQUIRED"); return; }
                
                fetch('${DeepseekApiConstants.DEEPSEEK_GET_API_KEYS_URL}', {
                    method: 'GET',
                    headers: {
                        'Content-Type': 'application/json',
                        'Accept': 'application/json',
                        'Authorization': 'Bearer ' + token
                    },
                    credentials: 'include'
                })
                .then(response => {
                    return response.text();
                })
                .then(text => {
                    try {
                        const data = JSON.parse(text);
                        
                        // 预处理数据，只提取所需的API密钥信息
                        let apiKeys = [];
                        
                        // 尝试从data.api_keys中提取
                        if (data.data && Array.isArray(data.data.api_keys)) {
                            apiKeys = data.data.api_keys.map(key => ({
                                name: key.name,
                                sensitive_id: key.sensitive_id,
                                created_at: key.created_at,
                                last_use: key.last_use,
                                tracking_id: key.tracking_id
                            }));
                        } 
                        // 如果找不到，尝试从data.biz_data.api_keys中提取
                        else if (data.data && data.data.biz_data && Array.isArray(data.data.biz_data.api_keys)) {
                            apiKeys = data.data.biz_data.api_keys.map(key => ({
                                name: key.name,
                                sensitive_id: key.sensitive_id,
                                created_at: key.created_at,
                                last_use: key.last_use,
                                tracking_id: key.tracking_id
                            }));
                        }
                        
                        // 如果没有找到任何API密钥
                        if (apiKeys.length === 0) {
                            Android.onError("找不到API密钥数据");
                            return;
                        }
                        
                        // 将所有的密钥一次性发送，而不是分批
                        try {
                            const simplifiedResult = {
                                api_keys: apiKeys
                            };
                            Android.onKeysReceived(JSON.stringify(simplifiedResult));
                        } catch (e) {
                            Android.onError("KEY_DELIVERY_FAILED");
                        }
                    } catch (e) {
                        Android.onError("INVALID_RESPONSE");
                    }
                })
                .catch(error => {
                    Android.onError("KEY_FETCH_FAILED");
                });
            })();
        """.trimIndent()
    }

    /** 删除API密钥的脚本 */
    fun deleteKeyScript(trackingId: String): String {
        return """
            (function() {
                // Get token from storage
                function getFromStorage(key) {
                    try {
                        if (localStorage.getItem(key)) return localStorage.getItem(key);
                        if (sessionStorage.getItem(key)) return sessionStorage.getItem(key);
                        return null;
                    } catch (e) { return null; }
                }
                
                let token = getFromStorage('token') || 
                            getFromStorage('auth_token') || 
                            getFromStorage('accessToken') ||
                            getFromStorage('id_token') ||
                            getFromStorage('access_token');
                
                if (!token) { Android.onError("AUTH_REQUIRED"); return; }
                
                fetch('${DeepseekApiConstants.DEEPSEEK_DELETE_API_KEY_URL}', {
                    method: 'POST',
                    headers: {
                        'Content-Type': 'application/json',
                        'Accept': 'application/json',
                        'Authorization': 'Bearer ' + token
                    },
                    body: JSON.stringify({tracking_id: '${trackingId}'}),
                    credentials: 'include'
                })
                .then(response => {
                    return response.json();
                })
                .then(data => {
                    Android.onKeyDeleted(data.code === 0);
                })
                .catch(error => {
                    Android.onError("KEY_DELETE_FAILED");
                });
            })();
        """.trimIndent()
    }

    /** 获取授权令牌的脚本 */
    fun getAuthTokenScript(): String {
        return """
            (function() {
                return "done";
            })();
        """.trimIndent()
    }

    /** 注入令牌提取器的脚本 */
    fun injectTokenExtractorScript(): String {
        return """
            (function() {
                // Function to extract token from the page
                function extractAndStoreToken() {
                    try {
                        // Look for authorization token in network requests
                        const originalFetch = window.fetch;
                        
                        if (!window._fetchPatched) {
                            window._fetchPatched = true;
                            
                            window.fetch = function(url, options) {
                                // Check if options contain authorization header
                                if (options && options.headers) {
                                    let authHeader = null;
                                    
                                    // Get authorization header from options
                                    if (options.headers instanceof Headers) {
                                        authHeader = options.headers.get('authorization');
                                    } else if (typeof options.headers === 'object') {
                                        authHeader = options.headers.Authorization || options.headers.authorization;
                                    }
                                    
                                    // Store the token if found
                                    if (authHeader && authHeader.startsWith('Bearer ')) {
                                        const token = authHeader.substring(7);
                                        try {
                                            localStorage.setItem('auth_token', token);
                                        } catch (e) {
                                            // Ignore storage quota or privacy-mode errors without logging token data.
                                        }
                                    }
                                }
                                
                                // Call the original fetch
                                return originalFetch.apply(this, arguments);
                            };
                        }
                    } catch (e) {
                        // Ignore extractor setup errors without emitting console output.
                    }
                }
                
                // Run the extraction immediately
                extractAndStoreToken();
                
                // Also run extraction again after a delay to ensure the page is fully loaded
                setTimeout(extractAndStoreToken, 1000);
                
                return "Token extractor injected";
            })();
        """.trimIndent()
    }
}
