import 'generated/api.dart' as api;

/// A bounded, host-authorized code search query.
///
/// The path is interpreted by the platform owner. This value object does not
/// grant access, resolve a workspace, or retain file contents.
final class CodeSearchQuery {
  const CodeSearchQuery({
    required this.path,
    required this.patterns,
    required this.filePattern,
    required this.caseInsensitive,
    required this.literal,
    required this.contextLines,
    required this.maxResults,
  });

  final String path;
  final List<String> patterns;
  final String filePattern;
  final bool caseInsensitive;
  final bool literal;
  final int contextLines;
  final int maxResults;

  api.CodeSearchRequest toGenerated() => api.CodeSearchRequest(
    path: path,
    patterns: patterns,
    filePattern: filePattern,
    caseInsensitive: caseInsensitive,
    literal: literal,
    contextLines: contextLines,
    maxResults: maxResults,
  );
}

final class CodeSearchMatch {
  const CodeSearchMatch({
    required this.filePath,
    required this.firstMatchLine,
    required this.lineContent,
    required this.matchContext,
    required this.matchCount,
  });

  final String filePath;
  final BigInt firstMatchLine;
  final String lineContent;
  final String matchContext;
  final BigInt matchCount;

  factory CodeSearchMatch.fromGenerated(api.CodeSearchBlock block) =>
      CodeSearchMatch(
        filePath: block.filePath,
        firstMatchLine: block.firstMatchLine,
        lineContent: block.lineContent,
        matchContext: block.matchContext,
        matchCount: block.matchCount,
      );
}

final class CodeSearchReport {
  const CodeSearchReport({required this.filesSearched, required this.matches});

  final BigInt filesSearched;
  final List<CodeSearchMatch> matches;

  factory CodeSearchReport.fromGenerated(api.CodeSearchResult result) =>
      CodeSearchReport(
        filesSearched: result.filesSearched,
        matches: List.unmodifiable(
          result.blocks.map(CodeSearchMatch.fromGenerated),
        ),
      );
}

/// Cancellation for one search operation. It is an opaque signal only; it
/// does not own file permissions, a workspace, or a persistent search task.
final class CodeSearchCancellationHandle {
  CodeSearchCancellationHandle() : _inner = api.CodeSearchCancellation();

  final api.CodeSearchCancellation _inner;

  void cancel() => _inner.cancel();
}

/// Typed Flutter consumer for the shared Rust code-search algorithm.
///
/// The Rust implementation remains the algorithm and cancellation owner. The
/// port only maps domain values to generated FRB values and back.
final class CodeSearchPort {
  const CodeSearchPort({this.clientProtocolVersion = 1});

  final int clientProtocolVersion;

  Future<CodeSearchReport> search(CodeSearchQuery query) async =>
      CodeSearchReport.fromGenerated(
        await api.searchCode(
          clientProtocolVersion: clientProtocolVersion,
          request: query.toGenerated(),
        ),
      );

  Future<CodeSearchReport> searchCancellable(
    CodeSearchQuery query,
    CodeSearchCancellationHandle cancellation,
  ) async => CodeSearchReport.fromGenerated(
    await api.searchCodeCancellable(
      clientProtocolVersion: clientProtocolVersion,
      request: query.toGenerated(),
      cancellation: cancellation._inner,
    ),
  );
}
