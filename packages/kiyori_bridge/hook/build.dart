import 'dart:io';
import 'dart:convert';

import 'package:code_assets/code_assets.dart';
import 'package:flutter_rust_bridge_hooks/flutter_rust_bridge_hooks.dart';
import 'package:logging/logging.dart';

void main(List<String> args) async {
  await build(args, (input, output) async {
    // Cargo 跟踪源文件；workspace、锁文件与编译器选择也必须使资产构建失效。
    for (final relative in [
      '../../Cargo.toml',
      '../../Cargo.lock',
      '../../rust-toolchain.toml',
      '../../crates/kiyori_core/Cargo.toml',
      '../../crates/kiyori_ffi/Cargo.toml',
      '../../crates/kiyori_ffi/rust-toolchain.toml',
      '../../crates/kiyori_search/Cargo.toml',
    ]) {
      final dependency = input.packageRoot.resolve(relative);
      if (!File.fromUri(dependency).existsSync()) {
        throw StateError('Required build input is missing: $relative');
      }
      output.dependencies.add(dependency);
    }
    // 本地依赖位于 FFI crate 之外；每个共享 crate 的源码变化都必须使缓存失效。
    for (final crate in ['kiyori_core', 'kiyori_search']) {
      final sources = Directory.fromUri(
        input.packageRoot.resolve('../../crates/$crate/src/'),
      );
      for (final source
          in sources.listSync(recursive: true).whereType<File>()) {
        output.dependencies.add(source.uri);
      }
    }
    final cargoEnvironment = <String, String>{};
    if (input.config.code.targetOS == OS.android) {
      // native_toolchain_rust 的默认环境固定 API 35。公开环境覆盖必须沿用
      // Native Assets 请求的最低 API，否则 minSdk 26 可能打包需要新系统的库。
      if (input.config.code.targetArchitecture != Architecture.arm64) {
        throw UnsupportedError(
          'The prepared Android foundation target is arm64',
        );
      }
      final compiler = input.config.code.cCompiler;
      if (compiler == null)
        throw StateError('Android NDK compiler input is missing');
      final binaries = File.fromUri(compiler.compiler).parent.path;
      final suffix = Platform.isWindows ? '.cmd' : '';
      final api = input.config.code.android.targetNdkApi;
      final clang =
          '$binaries${Platform.pathSeparator}aarch64-linux-android$api-clang$suffix';
      final clangCpp =
          '$binaries${Platform.pathSeparator}aarch64-linux-android$api-clang++$suffix';
      if (!File(clang).existsSync() || !File(clangCpp).existsSync()) {
        throw StateError('Requested Android NDK API compiler is missing: $api');
      }
      cargoEnvironment.addAll({
        'CC_aarch64_linux_android': clang,
        'CXX_aarch64_linux_android': clangCpp,
        'CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER': clang,
      });
    }
    if (input.config.code.targetOS == OS.windows) {
      // hooks_runner 过滤环境变量；构建入口在 .dart_tool 写入经过预检的明确选择。
      // 把选择文件纳入依赖，切换 SDK/编译器不能误用先前缓存。
      final selection = input.packageRoot.resolve(
        '.dart_tool/selected_windows_toolchain.json',
      );
      final selected = jsonDecode(
        await File.fromUri(selection).readAsString(),
      ) as Map<String, dynamic>;
      final contractFile = input.packageRoot.resolve('../../toolchains.json');
      final contract = jsonDecode(
        await File.fromUri(contractFile).readAsString(),
      ) as Map<String, dynamic>;
      if (jsonEncode(selected['windows']) != jsonEncode(contract['windows']) ||
          selected['rustVersion'] != (contract['rust'] as Map)['version']) {
        throw StateError(
          'Windows tool selection differs from the pinned contract',
        );
      }
      output.dependencies.addAll([selection, contractFile]);
      cargoEnvironment.addAll(
        (selected['environment'] as Map).cast<String, String>(),
      );
      const linkerKey = 'CARGO_TARGET_X86_64_PC_WINDOWS_MSVC_LINKER';
      final linker = cargoEnvironment[linkerKey];
      if (linker == null || !File(linker).existsSync()) {
        throw StateError(
          'Activate the pinned Windows toolchain before building',
        );
      }
    }
    final logger = Logger.detached('kiyori.native_assets')
      ..level = Level.WARNING;
    logger.onRecord.listen((record) => stderr.writeln(record.message));
    await FlutterRustBridgeNativeAssetsBuilder(
      assetName: 'src/generated/frb_generated.io.dart',
      cratePath: '../../crates/kiyori_ffi',
      extraCargoBuildArgs: ['--locked'],
      extraCargoEnvironmentVariables: cargoEnvironment,
    ).run(input: input, output: output, logger: logger);
  });
}
