// 独立宿主生命周期测试；mock只验证ABI，不作为真实模型/驱动推理。
#include "neuron_harem_backend.h"
#include "neuron_harem_vae.h"

#include <algorithm>
#include <array>
#include <cstdlib>
#include <dlfcn.h>
#include <filesystem>
#include <fstream>
#include <iostream>
#include <sstream>
#include <stdexcept>
#include <sys/stat.h>
#include <unistd.h>

namespace {
using namespace kiyori::anima;
void require(bool valid, const char* reason) { if (!valid) throw std::runtime_error(reason); }
template<class F> void rejected(F action, size_t& count) {
    try { action(); } catch (const std::runtime_error&) { ++count; return; }
    throw std::runtime_error("invalid compiled source accepted");
}
size_t descriptors() {
    return static_cast<size_t>(std::distance(std::filesystem::directory_iterator("/proc/self/fd"), std::filesystem::directory_iterator{}));
}
void write(const std::filesystem::path& path, const std::vector<uint8_t>& bytes) {
    std::ofstream out(path, std::ios::binary | std::ios::trunc);
    out.write(reinterpret_cast<const char*>(bytes.data()), bytes.size()); out.close();
    require(out.good(), "compiled source fixture write failed");
}
std::vector<uint8_t> compiled(uint8_t branch = 9, uint8_t h = 0, uint8_t w = 0) { return {'A', 'N', 'I', 'M', branch, h, w, 73}; }
struct Temporary {
    std::filesystem::path root;
    Temporary() {
        char name[] = "/tmp/kiyori-dla-source-XXXXXX";
        const auto value = ::mkdtemp(name);
        require(value != nullptr, "compiled source temporary directory failed"); root = value;
    }
    ~Temporary() { std::error_code error; std::filesystem::remove_all(root, error); }
};
bool readonlyFileMapping(const NeuronCompiledSource& source) {
    std::ifstream maps("/proc/self/maps");
    std::string row;
    const auto address = reinterpret_cast<uintptr_t>(source.data());
    while (std::getline(maps, row)) {
        std::istringstream line(row);
        std::string range, mode, offset, device;
        uint64_t inode = 0;
        line >> range >> mode >> offset >> device >> inode;
        const auto split = range.find('-');
        if (split == std::string::npos) continue;
        const auto start = std::stoull(range.substr(0, split), nullptr, 16), end = std::stoull(range.substr(split + 1), nullptr, 16);
        if (start <= address && address < end)
            return mode == "r--p" && inode != 0 && source.size() <= end - address;
    }
    return false;
}
}  // namespace

int main(int argc, char** argv) {
    try {
        require(argc == 5, "expected mock, output directory, real DLA and exact bytes");
        Temporary temporary;
        std::filesystem::path path = temporary.root / "source.dla";
        const std::filesystem::path output = argv[2];
        void* controls = ::dlopen(argv[1], RTLD_NOW | RTLD_LOCAL);
        require(controls != nullptr, "compiled source mock open failed");
        const auto fault = reinterpret_cast<void (*)(int)>(::dlsym(controls, "animaFakeFault"));
        const auto live = reinterpret_cast<int (*)(int)>(::dlsym(controls, "animaFakeLive"));
        const auto calls = reinterpret_cast<int (*)()>(::dlsym(controls, "animaFakeCalls"));
        const auto borrowed = reinterpret_cast<int (*)(size_t)>(::dlsym(controls, "animaFakeCompiledByte"));
        const auto hook = reinterpret_cast<void (*)(void (*)(void*), void*)>(::dlsym(controls, "animaFakeComputeHook"));
        require(fault && live && calls && borrowed && hook, "compiled source mock controls missing");
        const size_t initial = descriptors();
        auto clear = [&] { require(!live(0) && !live(1) && !live(2) && descriptors() == initial, "compiled source resource leak"); };
        size_t accepted = 0, failures = 0;
        {
            auto original = std::make_shared<const std::vector<uint8_t>>(compiled());
            std::weak_ptr<const std::vector<uint8_t>> weak = original;
            NeuronCompiledSource source(original); original.reset();
            auto alias = source; source = {};
            require(!weak.expired() && alias.size() == 8 && alias.data()[7] == 73, "vector source ownership lost");
            alias = {}; require(weak.expired(), "vector source owner leaked"); ++accepted;
        }
        write(path, compiled());
        {
            auto source = NeuronCompiledSource::mapFile(path.string(), 8);
            require(descriptors() == initial + 1 && readonlyFileMapping(source) && source.data()[7] == 73, "mapping is not bounded readonly file-backed");
            auto alias = source; source = {};
            alias.verifyUnchanged(); require(alias.data()[0] == 'A', "mapping copy lost owner"); ++accepted;
        }
        clear();
        for (const std::string& name : std::vector<std::string>{"", std::string("a\0b", 3), std::string(4097, 'a'),
                                     (temporary.root / "missing").string(), temporary.root.string()})
            rejected([&] { NeuronCompiledSource::mapFile(name, 8); }, failures);
        for (size_t bytes : std::array<size_t, 5>{0, 7, 9, 512ULL * 1024 * 1024 + 1, SIZE_MAX})
            rejected([&] { NeuronCompiledSource::mapFile(path.string(), bytes); }, failures);
        const auto link = temporary.root / "link", fifo = temporary.root / "fifo";
        std::filesystem::create_symlink(path, link);
        require(::mkfifo(fifo.c_str(), 0600) == 0, "compiled source FIFO fixture failed");
        rejected([&] { NeuronCompiledSource::mapFile(link.string(), 8); }, failures);
        rejected([&] { NeuronCompiledSource::mapFile(fifo.string(), 8); }, failures);
        clear();
        for (int change = 0; change < 5; ++change) {
            write(path, compiled());
            {
                const auto source = NeuronCompiledSource::mapFile(path.string(), 8);
                if (change == 0) require(::truncate(path.c_str(), 4) == 0, "truncate fixture failed");
                if (change == 1) { std::filesystem::rename(path, temporary.root / "old"); write(path, compiled()); }
                if (change == 2) std::filesystem::remove(path);
                if (change == 3) write(path, compiled(10));
                if (change == 4) require(::chmod(path.c_str(), 0600) == 0, "chmod fixture failed");
                rejected([&] { source.verifyUnchanged(); }, failures);
            }
            clear();
        }
        write(path, compiled());
        std::vector<size_t> sizes(70, 2); sizes[0] = 6;
        std::array<int16_t, 3> input{1, -234, 32767}, result{};
        int16_t last = 1234, second = 0;
        std::vector<NeuronInputBytes> inputs(70, {&last, 2}); inputs[0] = {input.data(), 6};
        const std::vector<NeuronOutputBytes> outputs{{result.data(), 6}, {&second, 2}};
        {
            auto runtime = std::make_unique<NeuronRuntime>(argv[1]);
            auto source = NeuronCompiledSource::mapFile(path.string(), 8);
            NeuronByteGraph graph(*runtime, source, sizes, {6, 2}); runtime.reset(); source = {};
            require(descriptors() == initial + 1 && borrowed(0) == 'A' && borrowed(7) == 73, "driver source did not outlive caller");
            for (int iteration = 0; iteration < 2; ++iteration) {
                graph.execute(inputs, outputs);
                require(result == std::array<int16_t, 3>{-1, 234, -32767} && second == last && !live(2), "mapped byte graph execution differs");
            }
            ++accepted;
        }
        clear();
        for (int mode : {3, 4, 12, 20, 23}) {
            fault(mode);
            rejected([&] { NeuronRuntime runtime(argv[1]); NeuronByteGraph graph(runtime, NeuronCompiledSource::mapFile(path.string(), 8), sizes, {6, 2}); }, failures);
            clear();
        }
        fault(0);
        for (bool during : {false, true}) {
            write(path, compiled());
            {
                NeuronRuntime runtime(argv[1]);
                NeuronByteGraph graph(runtime, NeuronCompiledSource::mapFile(path.string(), 8), sizes, {6, 2});
                const int before = calls();
                if (during) hook([](void* value) { write(*static_cast<std::filesystem::path*>(value), compiled(10)); }, &path);
                else write(path, compiled(10));
                rejected([&] { graph.execute(inputs, outputs); }, failures);
                hook(nullptr, nullptr);
                require(calls() == before + (during ? 1 : 0) && !live(2), "mapped source change was not checked at execution boundary");
            }
            clear();
        }
        std::array<std::filesystem::path, 4> graphs;
        for (size_t graph = 0; graph < 4; ++graph) { graphs[graph] = temporary.root / ("graph" + std::to_string(graph)); write(graphs[graph], compiled(10 + graph)); }
        std::array<size_t, 4> loads{};
        HaremSourceLoader loader = [&](size_t graph) { ++loads.at(graph); return NeuronCompiledSource::mapFile(graphs.at(graph).string(), 8); };
        std::vector<uint8_t> primary(4032 * 2048 * 2), destination(primary.size());
        auto haremInputs = [&](size_t graph) {
            std::vector<size_t> bytes{4032 * (graph == 0 ? 68u : 2048u) * 2, 256 * 1024 * 2, 512};
            bytes.insert(bytes.end(), graph == 3 ? 65 : 63, 4096); bytes.insert(bytes.end(), 2, 4032 * 128 * 2);
            std::vector<NeuronInputBytes> values;
            for (auto size : bytes) values.push_back({primary.data(), size});
            return values;
        };
        auto target = [&](size_t graph) { return NeuronOutputBytes{destination.data(), 4032 * (graph == 3 ? 64u : 2048u) * 2}; };
        {
            NeuronRuntime runtime(argv[1]); NeuronHaremBackend backend(runtime, loader, 32);
            for (size_t iteration = 0; iteration < 2; ++iteration)
                for (size_t graph = 0; graph < 4; ++graph) backend.execute(graph, haremInputs(graph), target(graph));
            require(loads == std::array<size_t, 4>{1, 1, 1, 1} && live(0) == 4 && descriptors() == initial + 4, "mapped Harem cache lifetime differs");
            ++accepted;
        }
        clear();
        {
            NeuronRuntime runtime(argv[1]); NeuronHaremBackend backend(runtime, loader, 31);
            for (size_t graph = 0; graph < 3; ++graph) backend.execute(graph, haremInputs(graph), target(graph));
            rejected([&] { backend.execute(3, haremInputs(3), target(3)); }, failures);
            const auto before = loads;
            rejected([&] { backend.execute(0, haremInputs(0), target(0)); }, failures);
            require(loads == before && descriptors() == initial + 3, "mapped budget failure retried or leaked mapping");
        }
        clear();
        {
            NeuronRuntime runtime(argv[1]); NeuronHaremBackend backend(runtime, loader, 32);
            backend.execute(0, haremInputs(0), target(0)); write(graphs[0], compiled(11));
            rejected([&] { backend.execute(0, haremInputs(0), target(0)); }, failures);
            rejected([&] { backend.execute(0, haremInputs(0), target(0)); }, failures);
        }
        clear();
        auto vae = temporary.root / "vae";
        write(vae, compiled(14, 112, 144));
        HaremVaeSourceLoader vaeLoader = [&] { return NeuronCompiledSource::mapFile(vae.string(), 8); };
        const HaremVaeConfig config{112, 144, .001F, .0001F, 8};
        const std::vector<float> latent(112 * 144 * 16, 0);
        std::atomic_bool cancel{false};
        {
            NeuronRuntime runtime(argv[1]); NeuronHaremVae decoder(runtime, config, vaeLoader);
            const auto first = decoder.decode(latent, cancel), again = decoder.decode(latent, cancel);
            require(first && again && *first == *again && descriptors() == initial + 1 && live(0) == 1, "mapped VAE reuse differs");
            ++accepted;
        }
        clear();
        {
            NeuronRuntime runtime(argv[1]); NeuronHaremVae decoder(runtime, config, vaeLoader);
            hook([](void* value) { write(*static_cast<std::filesystem::path*>(value), compiled(14, 112, 143)); }, &vae);
            rejected([&] { decoder.decode(latent, cancel); }, failures); hook(nullptr, nullptr);
            rejected([&] { decoder.decode(latent, cancel); }, failures);
        }
        clear();
        size_t cancelled = 0;
        write(vae, compiled(14, 112, 144));
        for (int stop = 0; stop < 3; ++stop) {
            cancel.store(stop == 0);
            {
                NeuronRuntime runtime(argv[1]);
                HaremVaeSourceLoader cancelling = [&] {
                    auto source = vaeLoader();
                    if (stop == 1) cancel.store(true);
                    return source;
                };
                NeuronHaremVae decoder(runtime, config, cancelling);
                if (stop == 2) hook([](void* value) { static_cast<std::atomic_bool*>(value)->store(true); }, &cancel);
                require(!decoder.decode(latent, cancel), "mapped VAE cancellation published RGB"); hook(nullptr, nullptr);
                require(descriptors() == initial + (stop == 2 ? 1 : 0), "cancelled mapping retained at wrong boundary");
                ++cancelled;
            }
            clear();
        }
        {
            write(path, compiled());
            require(::truncate(path.c_str(), 512 * 1024 * 1024) == 0, "maximum source fixture failed");
            const auto maximum = NeuronCompiledSource::mapFile(path.string(), 512 * 1024 * 1024);
            require(readonlyFileMapping(maximum) && maximum.data()[0] == 'A', "maximum mapped extent rejected");
            ++accepted;
        }
        clear();
        size_t consumed = 0;
        const auto bytes = std::stoull(argv[4], &consumed);
        require(consumed == std::string(argv[4]).size(), "real DLA extent invalid");
        {
            const auto source = NeuronCompiledSource::mapFile(argv[3], bytes);
            require(readonlyFileMapping(source) && descriptors() == initial + 1 && source.size() >= 65536, "real DLA was not mapped readonly");
            std::ofstream windows(output / "mapped-windows.bin", std::ios::binary);
            for (size_t index = 0; index < 9; ++index) {
                const size_t offset = (source.size() - 65536) * index / 8;
                windows.write(reinterpret_cast<const char*>(source.data() + offset), 65536);
            }
            windows.close(); require(windows.good(), "mapped DLA window write failed");
            source.verifyUnchanged(); ++accepted;
        }
        clear(); ::dlclose(controls);
        std::cout << "{\"status\":\"mapped_neuron_source_verified\",\"accepted\":" << accepted << ",\"rejected\":" << failures
            << ",\"cancelled_without_rgb\":" << cancelled
            << ",\"readonly_file_backed\":true,\"fd_lifetimes_verified\":true,\"mock_runtime\":true,\"device_executed\":false}\n";
        return 0;
    } catch (const std::exception& error) { std::cerr << error.what() << '\n'; return 1; }
}
