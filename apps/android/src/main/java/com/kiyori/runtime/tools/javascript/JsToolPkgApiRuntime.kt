package com.kiyori.runtime.tools.javascript



internal fun buildToolPkgApiRuntimeScript(): String {
    return """
        (function() {
            var root = typeof globalThis !== 'undefined'
                ? globalThis
                : (typeof window !== 'undefined' ? window : this);
            var expose = root.__operitExpose;
            if (typeof expose !== 'function') {
                throw new Error('__operitExpose is unavailable');
            }

            function currentCallId() {
                return String(root.__operitCurrentCallId || '').trim();
            }

            function currentCallState() {
                var callId = currentCallId();
                return callId && typeof root.__operitGetCallState === 'function'
                    ? root.__operitGetCallState(callId)
                    : null;
            }

            function currentApiVersion() {
                var state = currentCallState();
                var context =
                    state && state.toolPkgApi && typeof state.toolPkgApi === 'object'
                        ? state.toolPkgApi
                        : null;
                var version = context && context.apiVersion;
                return typeof version === 'string' ? version.trim() : '';
            }

            function parseVersion(value) {
                var text = typeof value === 'string' ? value.trim() : '';
                var match = /^([0-9]+)\.([0-9]+)\.([0-9]+)$/.exec(text);
                if (!match) {
                    return null;
                }
                var parts = [Number(match[1]), Number(match[2]), Number(match[3])];
                if (parts.some(function(part) { return !Number.isInteger(part) || part > 2147483647; })) {
                    return null;
                }
                return { text: parts.join('.'), parts: parts };
            }

            function requireVersion(value, label) {
                var parsed = parseVersion(value);
                if (!parsed) {
                    throw new Error(label + ' must use major.minor.patch format');
                }
                return parsed;
            }

            function compareVersions(left, right) {
                for (var index = 0; index < 3; index += 1) {
                    if (left.parts[index] > right.parts[index]) return 1;
                    if (left.parts[index] < right.parts[index]) return -1;
                }
                return 0;
            }

            function unsupported(apiName, requiredVersion, currentVersion) {
                var currentText = currentVersion || 'unknown';
                throw new Error(
                    apiName + ' requires ToolPkg API ' + requiredVersion +
                    ', but manifest.api_version is ' + currentText + '.'
                );
            }

            function requireCurrentVersion(apiName) {
                var currentText = currentApiVersion();
                var current = parseVersion(currentText);
                if (!current) {
                    throw new Error(
                        apiName + ' requires a ToolPkg execution context with a valid manifest.api_version.'
                    );
                }
                return current;
            }

            function cleanNamespace(value) {
                if (typeof value !== 'string' || value.trim() !== value || !value) {
                    throw new Error('ToolPkg API namespace must be a non-empty trimmed string.');
                }
                var segments = value.split('.');
                for (var index = 0; index < segments.length; index += 1) {
                    if (!segments[index]) {
                        throw new Error('ToolPkg API namespace must not contain empty path segments.');
                    }
                }
                return value;
            }

            function normalizeVariants(apiName, variants) {
                if (!Array.isArray(variants) || variants.length === 0) {
                    throw new Error(apiName + ' must declare at least one API version variant.');
                }
                var normalized = [];
                for (var index = 0; index < variants.length; index += 1) {
                    var variant = variants[index];
                    if (!variant || typeof variant !== 'object' || Array.isArray(variant)) {
                        throw new Error(apiName + ' variant must be an object.');
                    }
                    if (typeof variant.invoke !== 'function') {
                        throw new Error(apiName + ' variant must declare an implementation function.');
                    }
                    var since = requireVersion(
                        variant.since,
                        apiName + ' variant since'
                    );
                    var until = variant.until != null
                        ? requireVersion(variant.until, apiName + ' variant until')
                        : null;
                    if (until && compareVersions(since, until) >= 0) {
                        throw new Error(
                            apiName + ' variant range [' + since.text + ', ' + until.text + ') is empty.'
                        );
                    }
                    // 同一个规范化范围只能有一个实现，否则分派会依赖声明顺序而静默覆盖。
                    if (normalized.some(function(existing) {
                        return compareVersions(existing.since, since) === 0 &&
                            ((!existing.until && !until) ||
                                (existing.until && until && compareVersions(existing.until, until) === 0));
                    })) {
                        throw new Error(apiName + ' has a duplicate API version range.');
                    }
                    normalized.push({
                        since: since,
                        until: until,
                        invoke: variant.invoke
                    });
                }
                normalized.sort(function(left, right) {
                    var cmp = compareVersions(left.since, right.since);
                    if (cmp !== 0) return cmp;
                    if (left.until && right.until) return compareVersions(left.until, right.until);
                    return left.until ? -1 : 1;
                });
                return normalized;
            }

            function selectVariant(apiName, introduced, normalizedVariants) {
                var current = requireCurrentVersion(apiName);
                if (compareVersions(current, introduced) < 0) {
                    unsupported(apiName, introduced.text, current.text);
                }
                var selected = null;
                for (var index = 0; index < normalizedVariants.length; index += 1) {
                    var variant = normalizedVariants[index];
                    if (compareVersions(current, variant.since) >= 0) {
                        if (!variant.until || compareVersions(current, variant.until) < 0) {
                            selected = variant;
                        }
                    }
                }
                if (!selected) {
                    throw new Error(
                        apiName + ' has no implementation for ToolPkg API ' + current.text + '.'
                    );
                }
                return selected.invoke;
            }

            function versionedMethod(apiName, variants) {
                var normalizedName = cleanNamespace(apiName);
                var normalizedVariants = normalizeVariants(normalizedName, variants);
                var introduced = normalizedVariants[0].since;
                return function() {
                    var invoke = selectVariant(normalizedName, introduced, normalizedVariants);
                    return invoke.apply(this, arguments);
                };
            }

            function method() {
                var variants = [];
                var pendingRanges = [];
                var builder = {
                    __operitToolPkgApiMethod: true,
                    since: function(apiVersion, invoke) {
                        if (typeof invoke === 'function') {
                            variants.push({
                                since: apiVersion,
                                until: null,
                                invoke: invoke
                            });
                        } else {
                            pendingRanges.push({ since: apiVersion, until: null });
                        }
                        return builder;
                    },
                    between: function(minInclusive, maxExclusive, invoke) {
                        if (typeof invoke === 'function') {
                            variants.push({
                                since: minInclusive,
                                until: maxExclusive,
                                invoke: invoke
                            });
                        } else {
                            pendingRanges.push({ since: minInclusive, until: maxExclusive });
                        }
                        return builder;
                    },
                    implement: function(invoke) {
                        if (typeof invoke !== 'function') {
                            throw new Error('ToolPkg API method implement() requires a function.');
                        }
                        if (pendingRanges.length === 0) {
                            throw new Error('ToolPkg API method implement() requires at least one pending since() or between() range.');
                        }
                        for (var i = 0; i < pendingRanges.length; i += 1) {
                            variants.push({
                                since: pendingRanges[i].since,
                                until: pendingRanges[i].until,
                                invoke: invoke
                            });
                        }
                        pendingRanges = [];
                        return builder;
                    },
                    build: function(apiName) {
                        if (pendingRanges.length > 0) {
                            throw new Error(apiName + ' has unbound version ranges; call implement(fn).');
                        }
                        return versionedMethod(apiName, variants);
                    }
                };
                return builder;
            }

            function isAtLeast(requiredVersion) {
                var current = parseVersion(currentApiVersion());
                var required = parseVersion(requiredVersion);
                if (!current || !required) {
                    return false;
                }
                return compareVersions(current, required) >= 0;
            }

            function isV2() {
                return isAtLeast('2.0.0');
            }

            function namespace(publicName, members) {
                var normalizedNamespace = cleanNamespace(publicName);
                if (!members || typeof members !== 'object' || Array.isArray(members)) {
                    throw new Error(normalizedNamespace + ' members must be an object.');
                }
                var output = {};
                Object.keys(members).forEach(function(memberName) {
                    var member = members[memberName];
                    output[memberName] =
                        member &&
                        member.__operitToolPkgApiMethod === true &&
                        typeof member.build === 'function'
                            ? member.build(normalizedNamespace + '.' + memberName)
                            : member;
                });
                return output;
            }

            expose('__operitToolPkgApi', {
                currentCallId: currentCallId,
                currentVersion: currentApiVersion,
                isAtLeast: isAtLeast,
                isV2: isV2,
                namespace: namespace,
                method: method
            });
        })();
    """.trimIndent()
}
