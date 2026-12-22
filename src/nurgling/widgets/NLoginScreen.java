package nurgling.widgets;

import haven.*;
import nurgling.NConfig;
import nurgling.conf.NCharTags;
import nurgling.plugins.NPluginManager;
import nurgling.widgets.login.NActionLink;
import nurgling.widgets.login.NBackdrop;
import nurgling.widgets.login.NLoginPanel;
import nurgling.widgets.login.NLoginStatusBar;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.URL;
import java.net.URLConnection;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

/**
 * Login screen: the art as it always was, a scrim on its left edge, and on it the login form with
 * saved accounts ({@link NLoginPanel}), plus a status line along the bottom. Saved accounts are
 * token-only; nothing here writes a password anywhere.
 */
public class NLoginScreen extends LoginScreen {
    private static final int MAX_RETRY_ATTEMPTS = 5;
    private static final long BASE_RETRY_DELAY_MS = 1000;
    private static final long MAX_RETRY_DELAY_MS = 30000;
    private static final int VERSION_CHECK_TIMEOUT_MS = 2000;
    private static final int MARGIN = UI.scale(64);

    private IButton discordBtn;
    private NLoginStatusBar statusbar;
    /* Bot mode: set by the server's "login" prompt, cleared once an automatic attempt is sent. */
    private boolean autoPending = false;
    private int retryAttempt = 0;
    private long nextRetryTime = 0;
    /* Account of the attempt in flight; it becomes "last used" if the screen closes on success. */
    private String pending = null;
    /* Fixed top for the form: it is centred once per window size and then stays put, so the form
     * growing or shrinking (password vs saved account, connecting) never moves what is on screen. */
    private int formtop = -1;
    /* Vertical room for the form, between the top margin and the status line. */
    private int formmin = 0, formmax = 0;
    /* Plugin additions: links under the form, and content shown in the form's place. */
    private final List<NActionLink> actions = new ArrayList<>();
    private Widget panel = null;
    /* The "Log in to several" groups, one click each; above the links. */
    private nurgling.widgets.login.NGroupLinks groupLinks = null;
    private boolean announced = false;
    /* The server is waiting for credentials and none have been sent since. */
    private volatile boolean prompt = false;
    private volatile String lasterr = null;

    /**
     * Compares two version strings numerically.
     * @return true if remoteVersion is greater than localVersion
     */
    private static boolean isRemoteVersionNewer(String remoteVersion, String localVersion) {
        if (remoteVersion == null || localVersion == null) {
            return false;
        }
        String[] remoteParts = remoteVersion.trim().split("\\.");
        String[] localParts = localVersion.trim().split("\\.");

        int maxLength = Math.max(remoteParts.length, localParts.length);
        for (int i = 0; i < maxLength; i++) {
            int remotePart = i < remoteParts.length ? parseVersionPart(remoteParts[i]) : 0;
            int localPart = i < localParts.length ? parseVersionPart(localParts[i]) : 0;

            if (remotePart > localPart) {
                return true;
            } else if (remotePart < localPart) {
                return false;
            }
        }
        return false; // versions are equal
    }

    private static int parseVersionPart(String part) {
        try {
            return Integer.parseInt(part);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    public NLoginScreen(String hostname) {
        super(hostname);
        /* decode the character screen's art now, so the switch after logging in does not stall on it */
        nurgling.widgets.charsel.CharselBridge.preload();
        discordBtn = add(new IButton("nurgling/hud/buttons/discord/", "u", "d", "h") {
            @Override
            public void click() {
                try {
                    ui.wnd.toolkit().browse(java.net.URI.create("https://discord.com/invite/3YF5yaKKPn"));
                } catch (Exception e) {
                    System.err.println("[NLoginScreen] Failed to open Discord link: " + e.getMessage());
                }
            }
        });
        statusbar = add(new NLoginStatusBar(HttpStatus.mond.get(), sz.x - (2 * MARGIN)));
        layout();
        groupLinks = add(new nurgling.widgets.login.NGroupLinks(NBackdrop.SCRIMW - (2 * MARGIN),
                nurgling.sessions.SessionManager.getInstance().multiLogin().groups(), this::runGroup), Coord.z);
        addAction(nurgling.i18n.L10n.get("multilogin.link"), this::showMultiLogin);
        startVersionCheck();
    }

    /* Upload the character screen's art under the login art (see CharselBridge.warm), so the
     * switch after logging in has it ready on its first frame. */
    @Override
    public void draw(GOut g) {
        nurgling.widgets.charsel.CharselBridge.warm(g);
        super.draw(g);
    }

    /* Both are called from the LoginScreen constructor, before this class's fields are set. */
    @Override
    protected Widget mkbg() {
        return (new NBackdrop(() -> bg, NBackdrop.SCRIMW));
    }

    @Override
    protected Widget mkcredbox() {
        return (new NLoginPanel(confname, this::submit, () -> wdgmsg("cancel")));
    }

    /* The Steam button is part of the form (NLoginPanel), not loose on the art. */
    @Override
    protected void mksteambtn() {
    }

    private NLoginPanel panel() {
        return ((NLoginPanel) login);
    }

    /* LoginScreen centres the art-sized screen in the window; lay out again whenever that moves. */
    @Override
    public void presize() {
        super.presize();
        if (statusbar != null)
            layout();
    }

    /* The form sits on the scrim; Options and Discord top right; the status line along the bottom.
     * Everything is kept inside the part of the art the window actually shows, since a window
     * shorter than the art crops it top and bottom. */
    private void layout() {
        int vtop = 0, vbot = sz.y;
        if (parent != null) {
            vtop = Math.max(0, -c.y);
            vbot = Math.min(sz.y, parent.sz.y - c.y);
        }
        optbtn.move(Coord.of(sz.x - optbtn.sz.x - UI.scale(20), vtop + UI.scale(20)));
        discordBtn.move(Coord.of(optbtn.c.x - UI.scale(12) - discordBtn.sz.x, optbtn.c.y + ((optbtn.sz.y - discordBtn.sz.y) / 2)));
        statusbar.move(Coord.of(MARGIN, vbot - statusbar.sz.y - UI.scale(10)));
        formmin = vtop + UI.scale(40);
        formmax = statusbar.c.y - UI.scale(12);
        if (!actions.isEmpty()) {
            int ay = formmax - actions.get(0).sz.y, ax = MARGIN;
            for (NActionLink a : actions) {
                a.move(Coord.of(ax, ay));
                ax += a.sz.x + UI.scale(16);
            }
            formmax = ay - UI.scale(12);
        }
        /* Only while shown: a panel in the form's place gets the room back. */
        if ((groupLinks != null) && groupLinks.visible() && (groupLinks.sz.y > 0)) {
            groupLinks.move(Coord.of(MARGIN, formmax - groupLinks.sz.y));
            formmax = groupLinks.c.y - UI.scale(10);
        }
        if (panel != null)
            panel.move(Coord.of(MARGIN, formmin));
        panel().budget(formmax - formmin);
        formtop = -1;
        placeform();
    }

    /* Centred on the form's tallest arrangement, then fixed: switching between password entry and a
     * saved account, or connecting, never moves what is on screen. */
    private void placeform() {
        if (formtop < 0)
            formtop = formmin + Math.max(0, ((formmax - formmin) - panel().stableh()) / 2);
        login.move(Coord.of(MARGIN, formtop));
    }

    /* The form changes height as it switches between password, saved-account and busy states. */
    @Override
    public void cresize(Widget ch) {
        if ((ch == login) && (statusbar != null))
            placeform();
    }

    @Override
    public void uimsg(String msg, Object... args) {
        if (msg == "login") {
            if (panel == null)
                login.show();
            /* Also how a cancelled attempt ends. */
            pending = null;
            panel().ready();
            prompt = true;
            if (NConfig.isBotMod())
                autoPending = true;
            if (!announced) {
                announced = true;
                NPluginManager.onLogin(this);
                /* A login run is still going (the user came back here with "+"): show its progress. */
                if ((panel == null) && nurgling.sessions.SessionManager.getInstance().multiLogin().running())
                    showMultiLogin();
            }
        } else if (msg == "prg") {
            if (panel == null)
                login.show();
            prompt = false;
            panel().busy((String) args[0]);
        } else if (msg == "error") {
            pending = null;
            lasterr = (String) args[0];
            panel().error((String) args[0]);
        } else {
            super.uimsg(msg, args);
        }
    }

    @Override
    public void tick(double dt) {
        super.tick(dt);
        if (autoPending && NConfig.isBotMod())
            attemptAutoLogin();
        if (ui != null)
            nurgling.sessions.commander.CommanderRun.loginScreen(ui.getLoop());
        showLoggedIn();
    }

    /* A login run has a character ready to show: switch to it from here, the UI thread, as a click
     * on its session tab would - but only from the login screen the window is showing. */
    private void showLoggedIn() {
        /* Sessions logged in in the background show up in the session tabs here at once, even the
         * very first one (the tab bar is otherwise only put up as a session comes on screen). */
        nurgling.sessions.SessionUIController ctrl = nurgling.sessions.SessionUIController.getInstance();
        if ((ctrl != null) && (ctrl.getCurrentUI() != ui) && (ui instanceof nurgling.NUI) && (ui.getLoop() != null) && (ui.getLoop().ui == ui))
            ctrl.attachToUI((nurgling.NUI) ui);
        nurgling.sessions.multilogin.LoginRun run = nurgling.sessions.SessionManager.getInstance().multiLogin().run();
        if ((run == null) || (ui == null) || (ui.getLoop() == null) || (ui.getLoop().ui != ui))
            return;
        nurgling.sessions.SessionContext s = run.takeShow();
        if (s != null)
            nurgling.sessions.SessionManager.getInstance().switchToSession(s.sessionId);
    }

    /**
     * Bot mode: logs in with the bot credentials, backing off exponentially between failures and
     * giving up (exiting) after {@link #MAX_RETRY_ATTEMPTS}, so a bad password can't hammer the auth
     * server into banning the account.
     */
    private void attemptAutoLogin() {
        if (retryAttempt >= MAX_RETRY_ATTEMPTS) {
            System.err.println("[NLoginScreen] Maximum retry attempts (" + MAX_RETRY_ATTEMPTS + ") reached. Auto-login disabled to prevent ban.");
            System.err.println("[NLoginScreen] Terminating game to prevent further connection attempts.");
            System.exit(1); // Exit code 1 indicates failure
            return;
        }
        long now = System.currentTimeMillis();
        if (now < nextRetryTime)
            return;
        autoPending = false;
        retryAttempt++;
        nextRetryTime = now + Math.min(BASE_RETRY_DELAY_MS * (1L << retryAttempt), MAX_RETRY_DELAY_MS);
        System.out.println("[NLoginScreen] Auto-login attempt " + retryAttempt + "/" + MAX_RETRY_ATTEMPTS);
        if (NConfig.botmod.pass != null) {
            send(new AuthClient.NativeCred(NConfig.botmod.user, NConfig.botmod.pass), false);
            return;
        }
        /* No password: use the "remember me" token, re-saved as is, the same as clicking the saved account. */
        byte[] token = Bootstrap.gettoken(NConfig.botmod.user, confname);
        if (token == null) {
            System.err.println("[NLoginScreen] No saved token for " + NConfig.botmod.user + "; log in once with \"Remember me\".");
            System.exit(1);
        }
        send(new AuthClient.TokenCred(NConfig.botmod.user, token), true);
    }

    /* A manual attempt from the form; in bot mode it restarts the automatic retry budget. */
    private void submit(AuthClient.Credentials creds, boolean savepw) {
        autoPending = false;
        retryAttempt = 0;
        nextRetryTime = 0;
        send(creds, savepw);
    }

    private void send(AuthClient.Credentials creds, boolean savepw) {
        pending = creds.authname();
        prompt = false;
        lasterr = null;
        wdgmsg("login", creds, savepw);
    }

    /* ------------------------------------------------------------- plugin additions */

    /** Adds a link under the login form. For plugins, from {@code NPlugin.onLogin}. */
    public void addAction(String label, Runnable action) {
        NActionLink a = add(new NActionLink(label, action), Coord.z);
        actions.add(a);
        if (panel != null)
            a.hide();
        layout();
    }

    private void showMultiLogin() {
        showPanel(new nurgling.widgets.login.NMultiLoginPanel(this));
    }

    /* A group clicked under the form: log it in, and show the panel with the run's progress. */
    private void runGroup(nurgling.sessions.multilogin.LoginGroups.Group g) {
        nurgling.sessions.multilogin.MultiLogin ml = nurgling.sessions.SessionManager.getInstance().multiLogin();
        if (!ml.running() && (ui != null) && (ui.getLoop() != null)) {
            ml.groups().select(g);
            java.util.Map<String, String> picks = ml.runnable(g, confname);
            if (!picks.isEmpty())
                ml.start(ui.getLoop(), picks);
        }
        showMultiLogin();
    }

    /** The size a panel gets: the form's column on the scrim, down to the links. */
    public Coord panelSize() {
        return (Coord.of(NBackdrop.SCRIMW - (2 * MARGIN), Math.max(UI.scale(200), formmax - formmin)));
    }

    /** Shows {@code w} in the login form's place, replacing any earlier panel, until {@link #closePanel}. */
    public <T extends Widget> T showPanel(T w) {
        closePanel();
        panel = add(w, Coord.z);
        login.hide();
        for (NActionLink a : actions)
            a.hide();
        if (groupLinks != null)
            groupLinks.hide();
        layout();
        return (w);
    }

    /** Removes the panel, if any, and brings the login form back. */
    public void closePanel() {
        if (panel != null) {
            Widget p = panel;
            panel = null;
            p.reqdestroy();
        }
        login.show();
        for (NActionLink a : actions)
            a.show();
        /* The panel may have added, renamed or emptied groups. */
        if (groupLinks != null) {
            groupLinks.refresh();
            groupLinks.show();
        }
        layout();
    }

    /** The panel shown in the form's place, or null. */
    public Widget shownPanel() {
        return (panel);
    }

    /** Logs in as the form's Log in button does, without saving anything. Send only while {@link #ready}. */
    public void login(AuthClient.Credentials creds) {
        submit(creds, false);
    }

    /** True while the server is waiting for credentials and none have been sent. */
    public boolean ready() {
        return (prompt);
    }

    /** The server's last login error since the last attempt was sent, or null. */
    public String lastError() {
        return (lasterr);
    }

    /* The server only takes the login screen down once the connection is made. */
    @Override
    public void destroy() {
        if (pending != null)
            NCharTags.setUsed(pending, System.currentTimeMillis());
        super.destroy();
    }

    private void startVersionCheck() {
        /* The updater passes the ver URL of the channel the player is on; older launchers don't. */
        String channelUrl = System.getProperty("nurgling.updateurl");
        Object baseurl = channelUrl != null ? channelUrl : NConfig.get(NConfig.Key.baseurl);
        Thread checker = new HackThread(() -> {
            String local = readLocalVersion();
            String remote = null;
            if ((local != null) && (baseurl instanceof String)) {
                try {
                    URLConnection conn = new URL((String) baseurl).openConnection();
                    conn.setConnectTimeout(VERSION_CHECK_TIMEOUT_MS);
                    conn.setReadTimeout(VERSION_CHECK_TIMEOUT_MS);
                    try (BufferedReader in = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                        remote = in.readLine();
                    }
                } catch (IOException ignored) {
                    /* Offline or no update server: just no badge. */
                }
            }
            statusbar.versions(local, isRemoteVersionNewer(remote, local) ? remote.trim() : null);
        }, "Version check");
        checker.setDaemon(true);
        checker.start();
    }

    private static String readLocalVersion() {
        if (!new File("ver").isFile())
            return (null);
        try (BufferedReader in = Files.newBufferedReader(Paths.get("ver"), StandardCharsets.UTF_8)) {
            String line = in.readLine();
            return ((line == null) || line.trim().isEmpty()) ? null : line.trim();
        } catch (IOException e) {
            return (null);
        }
    }
}
