#!/system/bin/sh
# 更新前後のモジュールと管理アプリで状態・排他制御・設定解釈を共有する。
CONF_DIR="/data/adb/galaxy_game_diet"
PROC_DIR=/proc
BLOCK_DIR=/sys/block
DEV_BLOCK_DIR=/dev/block
CONF_FILE="$CONF_DIR/config.conf"
BASE_FILE="$CONF_DIR/saved_baseline.conf"
ACTIVE_FILE="$CONF_DIR/active_game"
PENDING_FILE="$CONF_DIR/restore_pending"
BOOT_FILE="$CONF_DIR/boot_id"
PID_FILE="$CONF_DIR/daemon.pid"
STAMP_FILE="$CONF_DIR/.daemon_cache_stamp"
PACKAGES_STAMP="$CONF_DIR/.packages_stamp"
AUTO_LIST="$CONF_DIR/auto_games.list"
INCLUDE_LIST="$CONF_DIR/include_games.list"
EXCLUDE_LIST="$CONF_DIR/exclude_games.list"
LOCK_DIR="$CONF_DIR/.apply.lock"
lock_owner=""
daemon_registered=0
LF='
'

read_value() {
    value=""
    { IFS= read -r value || [ -n "$value" ]; } 2>/dev/null < "$1"
}

# 保存したデバイス名も検証し、パーティション・リムーバブル媒体・USB 機器は除外する。
read_ahead_path() {
    case "$1" in sd[a-z]|ufs|ufs[0-9]|mmcblk[0-9]) ;; *) return 1 ;; esac
    path="$BLOCK_DIR/$1/queue/read_ahead_kb"
    [ -r "$path" ] && read_value "$BLOCK_DIR/$1/removable" && [ "$value" = 0 ] || return 1
    physical=$(readlink -f "$BLOCK_DIR/$1") || return 1
    case "$physical" in */usb[0-9]*/*) return 1 ;; esac
    return 0
}

select_read_ahead() {
    # userdata が指すパーティションの親を優先し、対応が不明なときは別の機器に書かない。
    for link in "$DEV_BLOCK_DIR/by-name/userdata" "$DEV_BLOCK_DIR/bootdevice/by-name/userdata"; do
        [ -L "$link" ] || continue
        partition=$(readlink -f "$link") || return 1
        partition=${partition##*/}
        for disk in "$BLOCK_DIR"/sd[a-z] "$BLOCK_DIR"/ufs "$BLOCK_DIR"/ufs[0-9] "$BLOCK_DIR"/mmcblk[0-9]; do
            [ -d "$disk/$partition" ] || continue
            device=${disk##*/}
            read_ahead_path "$device"
            return
        done
        return 1
    done
    # パーティション名のリンクを公開しない端末では主要な内蔵デバイスだけを調べる。
    for device in sda ufs0 ufs mmcblk0; do
        if read_ahead_path "$device"; then return 0; fi
    done
    return 1
}

strip_ws() {
    stripped=${1%%#*}
    stripped=${stripped#"${stripped%%[![:space:]]*}"}
    stripped=${stripped%"${stripped##*[![:space:]]}"}
}

load_config() {
    enabled=1
    cpu_focus=1
    sysbg_uclamp_max=35
    vm_io_tune=1
    game_swappiness=15
    trim_cached_on_enter=1
    drop_slab_on_enter=1
    thread_boost=1
    [ -f "$CONF_FILE" ] || return 0
    while IFS= read -r line || [ -n "$line" ]; do
        line=${line%%#*}
        case "$line" in *=*) ;; *) continue ;; esac
        strip_ws "${line%%=*}"
        key=$stripped
        strip_ws "${line#*=}"
        case "$key" in
            game_swappiness|sysbg_uclamp_max)
                case "$stripped" in
                    max) [ "$key" = sysbg_uclamp_max ] && sysbg_uclamp_max=max; continue ;;
                    ''|*[!0-9]*) continue ;;
                esac
                while [ "${stripped#0}" != "$stripped" ]; do stripped=${stripped#0}; done
                case "$stripped" in ''|????*) continue ;; esac
                if [ "$key" = game_swappiness ]; then
                    [ "$stripped" -le 60 ] && game_swappiness=$stripped
                elif [ "$stripped" -ge 15 ] && [ "$stripped" -le 100 ]; then
                    sysbg_uclamp_max=$stripped
                fi
                ;;
            *)
                case "$stripped" in 0|1) ;; *) continue ;; esac
                case "$key" in
                    enabled) enabled=$stripped ;;
                    cpu_focus) cpu_focus=$stripped ;;
                    vm_io_tune) vm_io_tune=$stripped ;;
                    mem_clean_on_enter) trim_cached_on_enter=$stripped; drop_slab_on_enter=$stripped ;;
                    trim_cached_on_enter) trim_cached_on_enter=$stripped ;;
                    drop_slab_on_enter) drop_slab_on_enter=$stripped ;;
                    thread_boost) thread_boost=$stripped ;;
                esac
                ;;
        esac
        :
    done < "$CONF_FILE" || return 1
    return 0
}

is_number() {
    case "$1" in ''|*[!0-9]*) return 1 ;; esac
}

# comm に空白や閉じ括弧があっても、最後の閉じ括弧以降の第17・20列を使う。
read_stat() {
    read_value "$PROC_DIR/$1/stat" || return 1
    fields=${value##*) }
    [ "$fields" != "$value" ] || return 1
    set -- $fields
    [ "$#" -ge 20 ] && is_number "${20}" && is_number "${17#-}" || return 1
    stat_start=${20}
    stat_nice=${17}
    stat_state=$1
}

read_boot_id() {
    read_value "$PROC_DIR/sys/kernel/random/boot_id" || return 1
    case "$value" in ''|*[!a-fA-F0-9-]*) return 1 ;; esac
    boot_id=$value
}

# 所有者固有の名前を削除できた一人だけが空ディレクトリを回収する。
# 観測後に別所有者が取得していても、そのファイルには触れない。
reclaim_lock() {
    set -- "$LOCK_DIR"/owner.*
    [ "$#" = 1 ] && [ -f "$1" ] || return 1
    owner=${1##*/owner.}
    owner_pid=${owner%%.*}
    owner=${owner#*.}
    owner_start=${owner%%.*}
    owner_boot=${owner#*.}
    is_number "$owner_pid" && is_number "$owner_start" || return 1
    case "$owner_boot" in ''|*[!a-fA-F0-9-]*) return 1 ;; esac
    [ "$1" = "$LOCK_DIR/owner.$owner_pid.$owner_start.$owner_boot" ] || return 1
    if [ "$owner_boot" = "$boot_id" ]; then
        if read_stat "$owner_pid"; then
            [ "$stat_start" != "$owner_start" ] || return 1
        else
            [ ! -d "$PROC_DIR/$owner_pid" ] && ! kill -0 "$owner_pid" 2>/dev/null || return 1
        fi
    fi
    rm "$1" 2>/dev/null && rmdir "$LOCK_DIR" 2>/dev/null
}

release_lock() {
    [ -n "$lock_owner" ] || return 0
    if read_value "$lock_owner" && [ "$value" = "$$ $self_start" ] && rm "$lock_owner" 2>/dev/null; then
        rmdir "$LOCK_DIR" 2>/dev/null
    fi
    lock_owner=""
}

acquire_lock() {
    read_boot_id && read_stat "$$" || return 1
    self_start=$stat_start
    attempts=0
    while ! mkdir "$LOCK_DIR" 2>/dev/null; do
        reclaim_lock && continue
        [ "$attempts" -lt "${1:-12}" ] || return 1
        attempts=$((attempts + 1))
        sleep 1
    done
    lock_owner="$LOCK_DIR/owner.$$.$self_start.$boot_id"
    if ! printf '%s %s\n' "$$" "$self_start" > "$lock_owner"; then
        rm -f "$lock_owner"
        rmdir "$LOCK_DIR" 2>/dev/null
        lock_owner=""
        return 1
    fi
    if [ "$daemon_registered" = 0 ]; then
        trap 'release_lock' 0
        trap 'exit 143' INT TERM HUP
    fi
}

# 起動識別子がなかった旧版からの初回移行時だけ、保存時刻と起動時刻を比較する。
legacy_state_is_current() {
    state_file=$BASE_FILE
    [ -f "$state_file" ] || state_file=$ACTIVE_FILE
    [ -f "$state_file" ] || return 0
    saved_time=$(stat -c %Y "$state_file" 2>/dev/null)
    if ! is_number "$saved_time" || [ ! -r "$PROC_DIR/stat" ]; then
        daemon_running upgrade
        return
    fi
    while IFS= read -r line || [ -n "$line" ]; do
        case "$line" in
            "btime "*)
                boot_time=${line#* }
                is_number "$boot_time" && [ "$saved_time" -ge "$boot_time" ]
                return
                ;;
        esac
    done < "$PROC_DIR/stat"
    return 1
}

prepare_boot() {
    reset_state=0
    if [ -f "$BOOT_FILE" ]; then
        read_value "$BOOT_FILE" || return 1
        [ "$value" != "$boot_id" ] || return 0
        reset_state=1
    elif ! legacy_state_is_current; then
        reset_state=1
    fi
    if [ "$reset_state" = 1 ]; then
        rm -f "$BASE_FILE" "$ACTIVE_FILE" "$PENDING_FILE" "$CONF_DIR"/nice.* \
            "$STAMP_FILE" || return 1
        if [ -f "$BOOT_FILE" ]; then rm -f "$PID_FILE" || return 1; fi
    fi
    printf '%s\n' "$boot_id" > "$BOOT_FILE.tmp" && mv "$BOOT_FILE.tmp" "$BOOT_FILE"
}

# PID の再利用と読み取り中の終了を考慮し、コマンド行の前後で開始時刻を確認する。
daemon_matches() {
    case "$1" in ''|0*|1|*[!0-9]*) return 1 ;; esac
    is_number "$2" && read_stat "$1" && [ "$stat_start" = "$2" ] || return 1
    command_line=$(cat "$PROC_DIR/$1/cmdline" 2>/dev/null | tr '\000' '\n')
    executable=${command_line%%"$LF"*}
    script=${command_line#*"$LF"}
    case "$executable" in sh|*/sh) ;; *) return 1 ;; esac
    case "$script" in
        "$MODDIR/daemon.sh"|/data/adb/modules/galaxy_game_diet/daemon.sh|/data/adb/modules_update/galaxy_game_diet/daemon.sh) ;;
        *) return 1 ;;
    esac
    read_stat "$1" && [ "$stat_start" = "$2" ] && [ "$stat_state" != Z ]
}

daemon_running() {
    read_value "$PID_FILE" || return 1
    daemon_pid=${value%% *}
    daemon_start=${value#* }
    if [ "$daemon_pid" = "$value" ]; then
        # 旧版の単一 PID は更新時の停止に限り、現在の開始時刻を固定して検証する。
        [ "$1" = upgrade ] && is_number "$daemon_pid" && read_stat "$daemon_pid" || return 1
        daemon_start=$stat_start
    fi
    daemon_matches "$daemon_pid" "$daemon_start"
}

stop_daemon() {
    if daemon_running "$1"; then
        kill "$daemon_pid" 2>/dev/null || true
        retries=0
        while [ "$retries" -lt 20 ] && daemon_matches "$daemon_pid" "$daemon_start"; do
            sleep 0.1
            retries=$((retries + 1))
        done
        if daemon_matches "$daemon_pid" "$daemon_start"; then
            kill -9 "$daemon_pid" 2>/dev/null || true
            retries=0
            while [ "$retries" -lt 5 ] && daemon_matches "$daemon_pid" "$daemon_start"; do
                sleep 0.1
                retries=$((retries + 1))
            done
            daemon_matches "$daemon_pid" "$daemon_start" && return 1
        fi
    fi
    rm -f "$PID_FILE" "$STAMP_FILE"
}

needs_recovery() {
    [ -f "$PENDING_FILE" ] || { [ -f "$BASE_FILE" ] && [ ! -f "$ACTIVE_FILE" ]; }
}
