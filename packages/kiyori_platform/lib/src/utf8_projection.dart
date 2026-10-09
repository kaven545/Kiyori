import 'dart:convert';
import 'dart:typed_data';

/// channel 字节投影保留前导 BOM；损坏编码由调用方明确报告，不能替换或截断。
String decodeUtf8PreservingBom(Uint8List bytes) {
  final text = utf8.decode(bytes, allowMalformed: false);
  return bytes.length >= 3 &&
          bytes[0] == 0xef &&
          bytes[1] == 0xbb &&
          bytes[2] == 0xbf
      ? '\uFEFF$text'
      : text;
}
