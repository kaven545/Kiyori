import 'dart:convert';

import 'generated/api.dart';

const _minI64 = -9223372036854775808;
const _maxI64 = 9223372036854775807;

/// A UTF-16 span returned by the shared memory chunk planner.
final class MemoryChunkSpan {
  const MemoryChunkSpan({required this.start, required this.end});

  final int start;
  final int end;
}

final class MemoryDocumentPlan {
  const MemoryDocumentPlan(this.spans);

  final List<MemoryChunkSpan> spans;

  factory MemoryDocumentPlan.fromJson(String source) {
    final value = jsonDecode(source);
    if (value is! List<Object?>) {
      throw const FormatException('Memory document plan must be a list');
    }
    final spans = <MemoryChunkSpan>[];
    var previousStart = 0;
    for (var index = 0; index < value.length; index++) {
      final row = value[index];
      if (row is! List<Object?> || row.length != 2) {
        throw FormatException('Invalid memory chunk span at index $index');
      }
      final start = _int(row[0], 'memory chunk start');
      final end = _int(row[1], 'memory chunk end');
      if (start < 0 || end <= start || (index > 0 && start < previousStart)) {
        throw FormatException('Invalid memory chunk span at index $index');
      }
      previousStart = start;
      spans.add(MemoryChunkSpan(start: start, end: end));
    }
    return MemoryDocumentPlan(List.unmodifiable(spans));
  }
}

final class MemoryGraphScore {
  const MemoryGraphScore({required this.id, required this.score});

  final BigInt id;
  final double score;
}

final class MemoryGraphEdge {
  const MemoryGraphEdge({
    required this.source,
    required this.target,
    required this.weight,
  });

  final BigInt source;
  final BigInt target;
  final double weight;
}

/// A host-scoped numeric snapshot. It contains no document text, paths or
/// database handles; the host remains responsible for scope and permissions.
final class MemoryGraphRequest {
  const MemoryGraphRequest({
    required this.scope,
    required this.scores,
    required this.edges,
    required this.edgeWeight,
  });

  final List<BigInt> scope;
  final List<MemoryGraphScore> scores;
  final List<MemoryGraphEdge> edges;
  final double edgeWeight;

  String toJson() {
    final scopeJson = scope.map(_i64).join(',');
    final scoresJson = scores
        .map(
          (score) => '{"id":${_i64(score.id)},"score":${_number(score.score)}}',
        )
        .join(',');
    final edgesJson = edges
        .map(
          (edge) =>
              '{"source":${_i64(edge.source)},"target":${_i64(edge.target)},"weight":${_number(edge.weight)}}',
        )
        .join(',');
    return '{"version":1,"scope":[$scopeJson],"scores":[$scoresJson],'
        '"edges":[$edgesJson],"edgeWeight":${_number(edgeWeight)}}';
  }
}

final class MemoryGraphProjection {
  const MemoryGraphProjection({
    required this.seedIds,
    required this.boosts,
    required this.traversed,
  });

  final List<BigInt> seedIds;
  final List<MemoryGraphScore> boosts;
  final int traversed;

  factory MemoryGraphProjection.fromJson(String source) {
    final value = jsonDecode(source);
    if (value is! Map<Object?, Object?>) {
      throw const FormatException('Memory graph projection must be a map');
    }
    final seedValues = value['seedIds'];
    final boostValues = value['boosts'];
    if (seedValues is! List<Object?> || boostValues is! List<Object?>) {
      throw const FormatException('Invalid memory graph projection lists');
    }
    final seeds = seedValues.map((value) => _bigInt(value, 'seed id')).toList();
    final boosts = <MemoryGraphScore>[];
    for (var index = 0; index < boostValues.length; index++) {
      final row = boostValues[index];
      if (row is! Map<Object?, Object?>) {
        throw FormatException('Invalid memory graph boost at index $index');
      }
      boosts.add(
        MemoryGraphScore(
          id: _bigInt(row['id'], 'boost id'),
          score: _finite(row['score'], 'boost score'),
        ),
      );
    }
    final traversed = _int(value['traversed'], 'traversed edge count');
    if (traversed < 0) {
      throw const FormatException('Invalid traversed edge count');
    }
    return MemoryGraphProjection(
      seedIds: List.unmodifiable(seeds),
      boosts: List.unmodifiable(boosts),
      traversed: traversed,
    );
  }
}

typedef MemoryDocumentCoordinate = Future<String> Function({
  required int clientProtocolVersion,
  required String text,
});

typedef MemoryGraphCoordinate = Future<String> Function({
  required int clientProtocolVersion,
  required String snapshotJson,
});

/// Typed Flutter port for the shared memory algorithms.
///
/// This adapter plans text and projects an already-authorized numeric graph;
/// it does not read MemoryRepository, create embeddings, or own persistence.
final class MemoryPort {
  MemoryPort({
    MemoryDocumentCoordinate? plan,
    MemoryGraphCoordinate? project,
    int clientProtocolVersion = 1,
  }) : _plan = plan ?? planMemoryDocument,
       _project = project ?? projectMemoryGraph,
       _clientProtocolVersion = clientProtocolVersion;

  final MemoryDocumentCoordinate _plan;
  final MemoryGraphCoordinate _project;
  final int _clientProtocolVersion;

  Future<MemoryDocumentPlan> planDocument(String text) async =>
      MemoryDocumentPlan.fromJson(
        await _plan(clientProtocolVersion: _clientProtocolVersion, text: text),
      );

  Future<MemoryGraphProjection> projectGraph(
    MemoryGraphRequest request,
  ) async => MemoryGraphProjection.fromJson(
    await _project(
      clientProtocolVersion: _clientProtocolVersion,
      snapshotJson: request.toJson(),
    ),
  );
}

int _int(Object? value, String name) {
  if (value is! int) throw FormatException('Invalid $name');
  return value;
}

BigInt _bigInt(Object? value, String name) {
  if (value is! int) throw FormatException('Invalid $name');
  return BigInt.from(value);
}

String _i64(BigInt value) {
  if (value < BigInt.from(_minI64) || value > BigInt.from(_maxI64)) {
    throw const FormatException('Memory graph id exceeds signed 64-bit range');
  }
  return value.toString();
}

double _finite(Object? value, String name) {
  if (value is! num || !value.isFinite) throw FormatException('Invalid $name');
  return value.toDouble();
}

String _number(double value) {
  if (!value.isFinite) {
    throw const FormatException('Memory graph number must be finite');
  }
  return jsonEncode(value);
}
