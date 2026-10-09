#ifndef KIYORI_FILE_ACCESS_CHANNEL_H_
#define KIYORI_FILE_ACCESS_CHANNEL_H_

#include <flutter/binary_messenger.h>
#include <flutter/encodable_value.h>
#include <flutter/method_channel.h>
#include <windows.h>

#include <memory>

class KiyoriFileAccessChannel {
 public:
  KiyoriFileAccessChannel(HWND window, flutter::BinaryMessenger* messenger);
  ~KiyoriFileAccessChannel();
  bool HandleMessage(UINT message, WPARAM wparam);

 private:
  struct State;
  std::shared_ptr<State> state_;
  std::unique_ptr<flutter::MethodChannel<flutter::EncodableValue>> channel_;
};
#endif
