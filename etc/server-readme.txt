Run Nurgling bots on a server
=============================

HnH Scheduler can run your scenarios on a Linux server that is always on (a rented VPS is
fine), with no screen. You then manage it from a web page, from your PC or your phone,
and you can even play the game in the browser there.

You need
--------
- A Linux machine: x86-64 or ARM64, 2 GB of memory or more, about 2 GB of free disk.
  Ubuntu or Debian is the easy choice.
- A Haven password for each account (a Steam account needs one set on the Haven site).
- HnH Scheduler 1.7.0 or newer on your PC: Nurgling launcher -> Apps -> HnH Scheduler.

Install
-------
Log in to the server (SSH) and run:

    curl -fsSL https://github.com/aleksandrsvoboda/nurgling-release/releases/download/scheduler-server/nurgling-server.sh | bash

It installs Nurgling (with its own Java) and the scheduler into ~/nurgling-server, starts
them as a service that comes back after a reboot, and prints three things:
an address, a password and a pairing code. Write them down.

It asks one question: who may open the dashboard. "Anyone with the password" is the
easy choice; "only this machine" is the safe one (you connect over an SSH tunnel or
Tailscale).

Connect your PC
---------------
1. HnH Scheduler -> Settings -> Server: paste the pairing code, click Connect.
2. Click "Send to server": your characters, account passwords, schedules, scenarios,
   areas, routes, bot settings and plugins go to the server.
3. Open the address in a browser (or switch the app to "Server") and sign in with the
   password. Your browser warns once about the certificate: it is the server's own.

Everything else
---------------
After the install, ~/nurgling-server/README.txt on the server explains it all: start,
stop, status, updates, a new password, Play in the browser, who can get in, and what to
do when something goes wrong.

    ~/nurgling-server/stop.sh      stop it        ~/nurgling-server/start.sh   start it
    ~/nurgling-server/update.sh    update it      ~/nurgling-server/uninstall.sh

Your account passwords are stored on the server so it can log in by itself: use a host
you trust.
