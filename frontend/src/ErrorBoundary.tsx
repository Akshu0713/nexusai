import { Component, type ReactNode } from 'react'

/** A crash on one screen leaves the sidebar usable, so the person can go somewhere else. */
export default class ErrorBoundary extends Component<{ children: ReactNode }, { failed: boolean }> {
  state = { failed: false }

  static getDerivedStateFromError() {
    return { failed: true }
  }

  render() {
    if (!this.state.failed) return this.props.children
    return (
      <main className="page">
        <p className="error">This screen stopped working.</p>
        <button onClick={() => this.setState({ failed: false })}>Try again</button>
      </main>
    )
  }
}
