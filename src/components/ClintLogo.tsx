import React from 'react';

interface ClintLogoProps {
  size?: number;
  color?: string;
  className?: string;
}

// Direct vector port of app/src/main/res/drawable/ic_clint_logo.xml
export const ClintLogo: React.FC<ClintLogoProps> = ({
  size = 48,
  color = 'var(--cb-primary)',
  className = '',
}) => (
  <svg
    width={size}
    height={size}
    viewBox="0 0 108 108"
    fill="none"
    xmlns="http://www.w3.org/2000/svg"
    className={className}
    aria-label="Clint Browser logo"
  >
    <path d="M54,32 L54,80" stroke={color} strokeWidth="2.7" strokeLinecap="round" />
    <path
      d="M54,32 A22,22,0,0,1,76,54 A22,22,0,0,1,54,76 A22,22,0,0,1,32,54 A22,22,0,0,1,54,32 Z"
      stroke={color}
      strokeWidth="3.8"
    />
    <path d="M32,54 L76,54" stroke={color} strokeWidth="2.7" />
    <path d="M54,32 Q30,54,54,76" stroke={color} strokeWidth="2.7" />
    <path d="M54,32 Q78,54,54,76" stroke={color} strokeWidth="2.7" />
    <path d="M54,22 L45,32 L63,32 Z" fill={color} />
    <path
      d="M50,80 L54,84 L58,80"
      stroke={color}
      strokeWidth="2.4"
      strokeLinejoin="round"
      strokeLinecap="round"
    />
    <path
      d="M81.2,64.0 L70.0,80.8 L76.4,80.8 L73.2,91.2 L84.4,74.4 L78.0,74.4 Z"
      fill={color}
      stroke={color}
      strokeWidth="1.5"
      strokeLinejoin="round"
    />
  </svg>
);
