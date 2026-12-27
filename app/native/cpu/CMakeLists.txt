target_sources(x11_server PRIVATE
    thread_affinity.cpp
    cpu_topology.cpp
    thread_scanner.cpp
    thread_placement.cpp
    thread_hints.cpp
    android12_hints.cpp
    thread_controller_jni.cpp
    thread_worker.cpp
    ../platform/adpf_api.cpp
)

# Force SSBS: keeps PSTATE.SSBS set across Wine's signal returns on arm64ec layers that were not
# rebuilt with the SSBS fix (loaded via LD_PRELOAD when the container/game toggle is on).
# sigaction/signal/bsd_signal must stay default-visible, so no -fvisibility=hidden here.
add_library(ssbs SHARED
        ssbs/ssbs_adapter.c
)

target_compile_options(ssbs PRIVATE -Wall -Wextra)

target_link_libraries(ssbs
        dl
)
