#include <errno.h>
#include <fcntl.h>
#include <linux/if_tun.h>
#include <net/if.h>
#include <signal.h>
#include <stddef.h>
#include <stdlib.h>
#include <stdio.h>
#include <string.h>
#include <sys/ioctl.h>
#include <sys/prctl.h>
#include <sys/socket.h>
#include <sys/types.h>
#include <sys/un.h>
#include <unistd.h>

namespace {

constexpr int kMihomoTunFd = 198;
constexpr char kSocketPrefix[] = "kiyori-mihomo-";

bool receiveTun(const char* name, pid_t parent) {
    const size_t prefixLength = sizeof(kSocketPrefix) - 1;
    if (strlen(name) != prefixLength + 32 || strncmp(name, kSocketPrefix, prefixLength) != 0 ||
        strspn(name + prefixLength, "0123456789abcdef") != 32) {
        return false;
    }
    const int connection = socket(AF_UNIX, SOCK_STREAM | SOCK_CLOEXEC, 0);
    if (connection < 0) return false;

    // The timeout covers both connect and recvmsg. Restoring it before exec keeps it out of Go.
    alarm(5);
    sockaddr_un endpoint{};
    endpoint.sun_family = AF_UNIX;
    memcpy(endpoint.sun_path + 1, name, strlen(name));
    const auto endpointLength = offsetof(sockaddr_un, sun_path) + 1 + strlen(name);
    if (connect(connection, reinterpret_cast<const sockaddr*>(&endpoint), endpointLength) != 0) {
        close(connection);
        return false;
    }
    ucred peer{};
    socklen_t peerLength = sizeof(peer);
    if (getsockopt(connection, SOL_SOCKET, SO_PEERCRED, &peer, &peerLength) != 0 ||
        peerLength != sizeof(peer) || peer.uid != geteuid() || peer.pid != parent) {
        close(connection);
        return false;
    }
    char payload{};
    iovec bytes{&payload, sizeof(payload)};
    alignas(cmsghdr) char control[CMSG_SPACE(sizeof(int))]{};
    msghdr packet{};
    packet.msg_iov = &bytes;
    packet.msg_iovlen = 1;
    packet.msg_control = control;
    packet.msg_controllen = sizeof(control);
    ssize_t length;
    do {
        length = recvmsg(connection, &packet, MSG_CMSG_CLOEXEC);
    } while (length < 0 && errno == EINTR);
    close(connection);
    alarm(0);

    // On malformed input main exits, closing every descriptor delivered by recvmsg.
    cmsghdr* rights = CMSG_FIRSTHDR(&packet);
    if (length != 1 || payload != 'K' || (packet.msg_flags & (MSG_CTRUNC | MSG_TRUNC)) ||
        rights == nullptr || rights->cmsg_level != SOL_SOCKET || rights->cmsg_type != SCM_RIGHTS ||
        rights->cmsg_len != CMSG_LEN(sizeof(int)) || CMSG_NXTHDR(&packet, rights) != nullptr) {
        return false;
    }
    int received;
    memcpy(&received, CMSG_DATA(rights), sizeof(received));
    ifreq interface{};
    if (ioctl(received, TUNGETIFF, &interface) != 0 ||
        (interface.ifr_flags & (IFF_TUN | IFF_NO_PI)) != (IFF_TUN | IFF_NO_PI)) {
        close(received);
        return false;
    }
    // F_DUPFD leaves the new fd open across exec and never replaces an occupied slot.
    const int inherited = fcntl(received, F_DUPFD, kMihomoTunFd);
    close(received);
    if (inherited != kMihomoTunFd) {
        if (inherited >= 0) close(inherited);
        return false;
    }
    return true;
}

} // namespace

int main(int argc, char** argv) {
    if (argc < 2 || argv[1] == nullptr || argv[1][0] == '\0') {
        fprintf(stderr, "Mihomo executable path is required\n");
        return 64;
    }

    const pid_t expected_parent = getppid();
    if (expected_parent == 1) {
        fprintf(stderr, "Kiyori parent process is unavailable\n");
        return 70;
    }
    // Linux 监听创建本进程的父线程退出。宿主必须让该线程存活到核心结束，
    // 不能从会回收的协程 worker 启动后立即返回；见 MihomoProcessLifetime.kt。
    if (prctl(PR_SET_PDEATHSIG, SIGTERM) != 0) {
        fprintf(stderr, "Unable to bind Mihomo lifetime to Kiyori: %s\n", strerror(errno));
        return 71;
    }
    if (getppid() != expected_parent) {
        fprintf(stderr, "Kiyori parent process exited during Mihomo startup\n");
        return 72;
    }

    const char* tunSocket = getenv("KIYORI_MIHOMO_TUN_SOCKET");
    if (tunSocket != nullptr) {
        if (!receiveTun(tunSocket, expected_parent)) {
            fprintf(stderr, "Mihomo TUN descriptor handoff failed\n");
            return 73;
        }
        unsetenv("KIYORI_MIHOMO_TUN_SOCKET");
    }
    execv(argv[1], &argv[1]);
    fprintf(stderr, "Unable to execute Mihomo: %s\n", strerror(errno));
    return 127;
}
