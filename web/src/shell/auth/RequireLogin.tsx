import { useEffect, type ReactNode } from "react";
import { hasAuthParams, useAuth } from "react-oidc-context";
import { useT } from "../i18n/useT";
import coopLogo from "../logo.png";
import type { LoginState } from "./oidc";

/**
 * Nothing of the back office is shown to somebody who is not signed in. Wrapped around the
 * whole application: an anonymous visitor is sent to the identity server, and comes back to
 * the page that was asked for.
 *
 * It never shows a login form of its own: the password is typed on the identity server's
 * page and nowhere else (authorization code flow with PKCE).
 */
export function RequireLogin({ children }: { children: ReactNode }) {
  const auth = useAuth();
  const t = useT();

  const mustSignIn =
    !auth.isAuthenticated && !auth.isLoading && !auth.activeNavigator && !auth.error && !hasAuthParams();

  useEffect(() => {
    if (mustSignIn) {
      const state: LoginState = { returnTo: window.location.pathname + window.location.search };
      void auth.signinRedirect({ state });
    }
  }, [mustSignIn, auth]);

  if (auth.error) {
    // The identity server is down, the clock is wrong, the login was cancelled ... Say so,
    // and offer the one thing that can help. Never loop back to the login page by itself.
    return (
      <main className="auth-screen" role="alert">
        <section className="auth-screen__card auth-screen__card--error">
          <div className="auth-screen__accent" aria-hidden="true" />
          <div className="auth-screen__body">
            <div className="auth-screen__logo-wrap">
              <img src={coopLogo} alt="" aria-hidden="true" className="auth-screen__logo" />
            </div>
            <div className="auth-screen__brand" aria-hidden="true">
              <span className="auth-screen__brand-primary">{t("shell.brand.name").text}</span>{" "}
              <span className="auth-screen__brand-secondary">{t("shell.brand.badge").text}</span>
            </div>
            <h1 className="auth-screen__error-title">{t("shell.auth.failed").text}</h1>
            <p className="auth-screen__error-detail">{auth.error.message}</p>
            <button
              type="button"
              className="auth-screen__retry"
              onClick={() => void auth.signinRedirect()}
            >
              {t("shell.auth.try_again").text}
            </button>
          </div>
        </section>
      </main>
    );
  }

  if (!auth.isAuthenticated) {
    return (
      <main className="auth-screen" aria-busy="true">
        <section className="auth-screen__card">
          <div className="auth-screen__accent" aria-hidden="true" />
          <div className="auth-screen__body">
            <div className="auth-screen__badge">
              <span className="auth-screen__badge-dot" aria-hidden="true" />
              <span>{t("shell.home.badge").text}</span>
            </div>

            <div className="auth-screen__logo-wrap">
              <img src={coopLogo} alt="" aria-hidden="true" className="auth-screen__logo" />
            </div>

            <div className="auth-screen__brand" aria-hidden="true">
              <span className="auth-screen__brand-primary">{t("shell.brand.name").text}</span>{" "}
              <span className="auth-screen__brand-secondary">{t("shell.brand.badge").text}</span>
            </div>
            <p className="auth-screen__sub">{t("shell.home.welcome_sub").text}</p>

            <div className="auth-screen__slide-track" aria-hidden="true">
              <div className="auth-screen__slide-bar" />
            </div>

            <p className="auth-screen__status">{t("shell.auth.signing_in").text}</p>
            <p className="auth-screen__hint">{t("shell.auth.signing_in_hint").text}</p>
          </div>
        </section>
      </main>
    );
  }

  return <>{children}</>;
}
