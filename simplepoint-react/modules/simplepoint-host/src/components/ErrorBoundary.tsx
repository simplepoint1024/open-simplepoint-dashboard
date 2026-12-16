import React, {ErrorInfo} from 'react';

interface ErrorBoundaryProps {
  children?: React.ReactNode;
  fallback?: React.ReactNode | ((retry: () => void) => React.ReactNode);
}

interface ErrorBoundaryState {
  hasError: boolean;
}

export class ErrorBoundary extends React.Component<ErrorBoundaryProps, ErrorBoundaryState> {
  constructor(props: ErrorBoundaryProps) {
    super(props);
    this.state = { hasError: false };
  }
  static getDerivedStateFromError() { return { hasError: true }; }
  override componentDidCatch(error: Error, errorInfo: ErrorInfo) {
    console.error('[ErrorBoundary] Component crashed:', error, errorInfo);
  }
  override render() {
    if (this.state.hasError) return typeof this.props.fallback === 'function'
      ? this.props.fallback(() => this.setState({hasError: false}))
      : this.props.fallback ?? null;
    return this.props.children as React.ReactNode;
  }
}
